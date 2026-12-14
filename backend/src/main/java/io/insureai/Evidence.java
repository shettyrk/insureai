package io.insureai;

import io.minio.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
@RestController
@RequestMapping("/api/v1")
class Evidence {
    final Core c;
    final Cases cases;
    final String scanner,bucket;
    final boolean local;
    final MinioClient store;
    Evidence(Core c,Cases cases,@Value("${CLAMAV_HOST:}")String scanner,@Value("${DEV_UNSCANNED:false}")boolean local,@Value("${S3_ENDPOINT:}")String endpoint,@Value("${S3_ACCESS_KEY:}")String access,@Value("${S3_SECRET_KEY:}")String secret,@Value("${S3_BUCKET:insureai-private}")String bucket) {
        this.c=c;
        this.cases=cases;
        this.scanner=scanner;
        this.local=local;
        this.bucket=bucket;
        if (endpoint.isBlank())store=null;
        else {
            var builder=MinioClient.builder().endpoint(endpoint);
            if (access.isBlank()&&secret.isBlank())builder.credentialsProvider(new io.minio.credentials.IamAwsProvider(null,new okhttp3.OkHttpClient()));
            else builder.credentials(access,secret);
            store=builder.build();
        }
    }
    static boolean isClaim(String kind) {
        Core.check(List.of("claims","inspections").contains(kind),"Unknown evidence type");
        return kind.equals("claims");
    }
    void access(String kind,UUID id,boolean write) {
        var a=c.actor();
        if (isClaim(kind)) {
            var claim=cases.claim(id,false);
            if (write) {
                a.require("CUSTOMER","CORPORATE_CUSTOMER","CLAIMS_OFFICER","CLAIMS_MANAGER");
                Core.check(!List.of("APPROVED","PARTIALLY_APPROVED","REJECTED","SETTLEMENT_PENDING","SETTLED","CLOSED").contains(claim.get("status")),"Case is locked");
            }
        } else {
            var i=cases.inspection(id);
            if (write) {
                a.require("INSPECTOR");
                Core.check("ASSIGNED".equals(i.get("status")),"Inspection is locked");
            }
        }
    }
    void scan(byte[] data)throws IOException {
        if (scanner.isBlank()) {
            if (local)return;
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Document scanner is unavailable");
        }
        try (Socket s=new Socket()) {
            s.connect(new InetSocketAddress(scanner,3310),3000);
            s.setSoTimeout(15000);
            var out=new DataOutputStream(s.getOutputStream());
            out.write("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII));
            for (int i=0;i<data.length;i+=8192) {
                int n=Math.min(8192,data.length-i);
                out.writeInt(n);
                out.write(data,i,n);
            }
            out.writeInt(0);
            out.flush();
            String reply=new String(s.getInputStream().readNBytes(512),StandardCharsets.UTF_8).replace("\0","").trim();
            Core.check(reply.equals("stream: OK"),"File failed malware screening");
        }
    }
    static String mime(byte[] b) {
        if (b.length>=8) {
            if (Arrays.equals(Arrays.copyOf(b,8),HexFormat.of().parseHex("89504e470d0a1a0a")))return "image/png";
            if (b[0]==(byte)255&&b[1]==(byte)216&&b[2]==(byte)255)return "image/jpeg";
            if (new String(b,0,5,StandardCharsets.US_ASCII).equals("%PDF-"))return "application/pdf";
        }
        throw new IllegalArgumentException("Unsupported evidence");
    }
    @NeedsPermission("evidence.upload") @PostMapping("/{kind:claims|inspections}/{id}/documents") @Transactional public Result upload(@PathVariable String kind,@PathVariable UUID id,@RequestParam String label,@RequestPart MultipartFile file)throws Exception {
        access(kind,id,true);
        Core.check(label.matches("[A-Za-z0-9 _-]{1,90}")&&file.getSize()>0&&file.getSize()<=8*1024*1024,"Invalid upload");
        byte[] bytes=file.getBytes();
        String mime=mime(bytes);
        Core.check(mime.equals(file.getContentType())&&(isClaim(kind)||mime.startsWith("image/")),"File type mismatch");
        scan(bytes);
        var a=c.actor();
        UUID doc=UUID.randomUUID();
        String payload=storeBytes(a.tenant()+"/"+kind+"/"+id+"/"+doc,bytes);
        c.db.update("insert into documents(id,tenant_id,claim_id,inspection_id,uploader,label,mime,digest,content) values(?,?,?,?,?,?,?,?,?)",doc,a.tenant(),isClaim(kind)?id:null,isClaim(kind)?null:id,a.id(),label,mime,Core.digest(bytes),payload);
        c.audit(id,"EVIDENCE_ADDED",doc.toString());
        return Result.ok(Map.of("id",doc));
    }
    @GetMapping("/{kind:claims|inspections}/{id}/documents") Result list(@PathVariable String kind,@PathVariable UUID id) {
        access(kind,id,false);
        return Result.ok(c.db.queryForList("select id,label,mime,created_at from documents where tenant_id=? and "+(isClaim(kind)?"claim_id":"inspection_id")+"=? order by created_at",c.actor().tenant(),id));
    }
    Map<String,Object> document(UUID id) {
        var row=c.one("select * from documents where id=? and tenant_id=?",id,c.actor().tenant());
        boolean claim=row.get("claim_id")!=null;
        access(claim?"claims":"inspections",(UUID)row.get(claim?"claim_id":"inspection_id"),false);
        return row;
    }
    String storeBytes(String path,byte[] bytes)throws Exception {
        String encrypted=c.seal(Base64.getEncoder().encodeToString(bytes));
        if (store==null)return encrypted;
        byte[] body=encrypted.getBytes(StandardCharsets.US_ASCII);
        store.putObject(PutObjectArgs.builder().bucket(bucket).object(path).stream(new ByteArrayInputStream(body),body.length,-1).contentType("application/octet-stream").build());
        return "s3:"+path;
    }
    byte[] bytes(Map<String,Object> doc)throws Exception {
        String payload=(String)doc.get("content");
        if (payload.startsWith("s3:")) {
            try (var in=store.getObject(GetObjectArgs.builder().bucket(bucket).object(payload.substring(3)).build())) {
                payload=new String(in.readAllBytes(),StandardCharsets.US_ASCII);
            }
        }
        return Base64.getDecoder().decode(c.open(payload));
    }
    @GetMapping("/documents/{id}/download") ResponseEntity<byte[]> download(@PathVariable UUID id)throws Exception {
        var doc=document(id);
        return ResponseEntity.ok().header("Content-Disposition","attachment; filename="+id).cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType((String)doc.get("mime"))).body(bytes(doc));
    }
}
