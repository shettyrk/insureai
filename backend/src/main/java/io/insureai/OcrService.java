package io.insureai;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
@Service
class OcrService {
    record Text(String value,String engine) {
    }
    Text extract(String mime,byte[] bytes)throws Exception {
        Path dir=Files.createTempDirectory("insureai-ocr");
        try {
            Path input=dir.resolve("evidence"),output=dir.resolve("extract.txt");
            Files.write(input,bytes);
            if (!mime.equals("application/pdf"))return new Text(image(input,dir.resolve("extract")),"tesseract");
            run("pdftotext","-f","1","-l","12","-layout",input.toString(),output.toString());
            String text=read(output);
            if (!text.isBlank())return new Text(text,"pdftotext");
            run("pdftoppm","-f","1","-l","3","-scale-to","1800","-png",input.toString(),dir.resolve("page").toString());
            StringBuilder scanned=new StringBuilder();
            try (var pages=Files.list(dir)) {
                for (var page:pages.filter(p->p.toString().endsWith(".png")).sorted().toList()) {
                    scanned.append(image(page,dir.resolve("scan"))).append('\n');
                    if (scanned.length()>16000)break;
                }
            }
            return new Text(scanned.substring(0,Math.min(16000,scanned.length())),"pdftoppm+tesseract");
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Extraction engine unavailable");
        } finally {
            try (var paths=Files.list(dir)) {
                for (var p:paths.toList())Files.deleteIfExists(p);
            }
            Files.deleteIfExists(dir);
        }
    }
    private String image(Path path,Path out)throws Exception {
        run("tesseract",path.toString(),out.toString());
        return read(Path.of(out+".txt"));
    }
    private String read(Path output)throws IOException {
        try (var reader=Files.newBufferedReader(output)) {
            char[] chars=new char[16000];
            int n=reader.read(chars);
            return n<1?"":new String(chars,0,n);
        }
    }
    private void run(String...args)throws IOException,InterruptedException {
        var proc=new ProcessBuilder(args).redirectError(ProcessBuilder.Redirect.DISCARD).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        try {
            if (!proc.waitFor(15,TimeUnit.SECONDS))throw new ResponseStatusException(HttpStatus.GATEWAY_TIMEOUT,"Extraction timed out");
            Core.check(proc.exitValue()==0,"Unreadable evidence");
        } finally {
            if (proc.isAlive())proc.destroyForcibly();
        }
    }
}
