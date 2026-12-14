package io.insureai;

import com.fasterxml.jackson.databind.*;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.*;
@SpringBootTest(properties= {
    "spring.datasource.url=jdbc:h2:mem:insurance;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","JWT_KEY=YWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWFhYWE=","DATA_KEY=YmJiYmJiYmJiYmJiYmJiYmJiYmJiYmJiYmJiYmJiYmI=","BOOTSTRAP_EMAIL=root@example.test","BOOTSTRAP_PASSWORD=test-password-only-01","DEV_UNSCANNED=true","INSURER_SALES_ENABLED=true","RAZORPAY_WEBHOOK_SECRET=local-fixture-secret","RAZORPAY_KEY_ID=test-fixture","RAZORPAY_KEY_SECRET=test-fixture-secret"
})
@AutoConfigureMockMvc
class LifecycleTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    static final String PASS="test-password-only-01";
    String tenant;
    @Autowired Core core;
    @org.springframework.boot.test.mock.mockito.MockBean AIProvider model;
    @org.springframework.boot.test.mock.mockito.MockBean PaymentTransport gatewayTransport;
    JsonNode request(String verb,String path,String token,Object body,int code)throws Exception {
        var req=switch (verb) {
            case "GET"->get("/api/v1"+path);
            case "PUT"->put("/api/v1"+path);
            default->post("/api/v1"+path);
        };
        if (token!=null)req.header("Authorization","Bearer "+token);
        if (body!=null)req.contentType("application/json").content(json.writeValueAsBytes(body));
        var result=mvc.perform(req).andExpect(status().is(code)).andReturn();
        return code==200?json.readTree(result.getResponse().getContentAsByteArray()).get("data"):null;
    }
    Map<String,String> person(String alias) {
        return Map.of("email",alias+"@example.test","name",alias,"password",PASS);
    }
    JsonNode login(String workspace,String email)throws Exception {
        return request("POST","/auth/login",null,Map.of("workspace",workspace,"email",email+"@example.test","password",PASS),200);
    }
    String token(String alias)throws Exception {
        return login(tenant,alias).get("accessToken").asText();
    }
    String workspace()throws Exception {
        tenant="t-"+UUID.randomUUID().toString().substring(0,12);
        var root=login("platform","root").get("accessToken").asText();
        request("POST","/tenants",root,Map.of("slug",tenant,"name",tenant,"admin",person("admin")),200);
        return token("admin");
    }
    String register(String alias)throws Exception {
        request("POST","/auth/register",null,Map.of("workspace",tenant,"person",person(alias)),200);
        return token(alias);
    }
    String employee(String admin,String role)throws Exception {
        return request("POST","/employees",admin,Map.of("role",role,"person",person(role)),200).get("id").asText();
    }
    void upload(String url,String label,String token,byte[] data,String mime)throws Exception {
        mvc.perform(multipart("/api/v1"+url+"/documents").file(new MockMultipartFile("file","evidence",mime,data)).param("label",label).header("Authorization","Bearer "+token)).andExpect(status().isOk());
    }
    @org.springframework.boot.test.mock.mockito.MockBean InsurerPartner partner;
    @Autowired Maintenance maintenance;
    @Test void insurerLinkedCaseUsesOnlyVerifiedHolderAndCaseEvidence()throws Exception {
        workspace();
        String customer=register("holder"),other=register("other");
        UUID tid=core.db.queryForObject("select id from tenants where slug=?",UUID.class,tenant);
        String config="insureai.partners."+tid+".insurers";
        System.setProperty(config,"fixture");
        try {
            var lookup=Map.of("insurer","fixture","policyNumber","ABC","consentCode","temporary");
            request("POST","/coverage/link",customer,lookup,422);
            core.db.update("update users set verified=true where tenant_id=?",tid);
            var policy=new InsurerCoverage.Verified("holder@example.test","ABC","revision-1","Fixture cover","MOTOR",
                LocalDate.now().minusDays(90),LocalDate.now().plusDays(90),"Submit the invoice.",List.of(),"Contact the claims desk.",Map.of("MOTOR",List.of("Invoice")),
                Map.of("MOTOR",new InsurerCoverage.FilingWindow(1,2)));
            org.mockito.Mockito.when(partner.fetch(org.mockito.ArgumentMatchers.isNull(),org.mockito.ArgumentMatchers.isNull(),org.mockito.ArgumentMatchers.any())).thenReturn(policy);
            request("POST","/coverage/link",other,lookup,422);
            var id=request("POST","/coverage/link",customer,lookup,200).get("id").asText();
            assertEquals(id,request("POST","/coverage/link",customer,lookup,200).get("id").asText());
            assertEquals("Fixture cover",request("GET","/policies",customer,null,200).get(0).path("name").asText());
            var incident=Map.of("policyId",id,"kind","MOTOR","incidentDate",LocalDate.now().toString(),"description","Broken window","amount",100);
            request("POST","/claims",other,incident,404);
            var claim="/claims/"+request("POST","/claims",customer,incident,200).get("id").asText();
            var opened=request("GET",claim+"/summary",customer,null,200);
            assertEquals("Invoice",opened.path("missingDocuments").get(0).asText());
            var deadlines=opened.path("deadlines");
            assertEquals(2,deadlines.size());
            assertEquals("NOTIFY_INSURER",deadlines.get(0).path("step").asText());
            assertEquals(LocalDate.now().plusDays(1).toString(),deadlines.get(0).path("dueOn").asText());
            assertEquals("DUE",deadlines.get(0).path("status").asText());
            assertEquals(2,deadlines.get(1).path("daysRemaining").asInt());
            UUID claimId=UUID.fromString(opened.path("claimId").asText());
            String reminders="select count(*) from notifications where tenant_id=? and subject=? and message like 'Notify your insurer%'";
            maintenance.remindFilingDeadlines(tid,LocalDate.now());
            maintenance.remindFilingDeadlines(tid,LocalDate.now());
            assertEquals(1,core.db.queryForObject(reminders,Integer.class,tid,claimId));
            assertEquals(2,core.db.queryForObject("select count(*) from claim_deadline_reminders where tenant_id=? and claim_id=?",Integer.class,tid,claimId));
            upload(claim,"invoice",customer,"%PDF-1.4 fixture".getBytes(),"application/pdf");
            var summary=request("GET",claim+"/summary",customer,null,200);
            assertEquals(0,summary.path("missingDocuments").size());
            assertEquals("Contact the claims desk.",summary.path("filingInstructions").asText());
            var upload=summary.path("uploads").get(0);
            assertEquals("Received for review",upload.path("review").asText());
            var reviewer=core.db.queryForObject("select id from users where tenant_id=? and role='TENANT_ADMIN'",UUID.class,tid);
            core.db.update("insert into ai_assessment_records(id,tenant_id,document_id,reviewer,protected_result) values(?,?,?,?,?)",
                UUID.randomUUID(),tid,UUID.fromString(upload.path("id").asText()),reviewer,core.seal(core.json(Map.of("unreadable",true,"text","private extraction"))));
            var guidance=request("GET",claim+"/summary",customer,null,200);
            assertTrue(guidance.path("uploads").get(0).path("review").asText().contains("clearer copy"));
            assertFalse(guidance.toString().contains("private extraction"));
            String acknowledgement=claim+"/filing-acknowledgement";
            var filed=Map.of("reference","CARRIER-4321","filedOn",LocalDate.now().toString());
            request("PUT",acknowledgement,other,filed,404);
            request("PUT",acknowledgement,customer,Map.of("reference","early","filedOn",LocalDate.now().minusDays(1).toString()),422);
            request("PUT",acknowledgement,customer,Map.of("reference","future","filedOn",LocalDate.now().plusDays(1).toString()),400);
            request("PUT",acknowledgement,customer,filed,200);
            request("PUT",acknowledgement,customer,filed,200);
            assertEquals(1,core.db.queryForObject("select count(*) from audit_logs where tenant_id=? and subject=? and action='CUSTOMER_REPORTED_FILING'",Integer.class,tid,UUID.fromString(guidance.path("claimId").asText())));
            assertFalse(request("GET",claim,customer,null,200).has("filing_acknowledgement"));
            var afterFiling=request("GET",claim+"/summary",customer,null,200);
            assertEquals("CARRIER-4321",afterFiling.path("customerReportedFiling").path("reference").asText());
            afterFiling.path("deadlines").forEach(d->assertEquals("COMPLETE",d.path("status").asText()));
            assertEquals(guidance.path("status"),afterFiling.path("status"));
            String exportPath="/api/v1"+claim+"/preparation-summary";
            var exported=mvc.perform(get(exportPath).header("Authorization","Bearer "+customer)).andExpect(status().isOk())
                .andReturn().getResponse();
            var packet=exported.getContentAsString();
            assertTrue(packet.contains("Broken window") && packet.contains("Contact the claims desk.") && packet.contains("clearer copy"));
            assertTrue(packet.contains("Customer-reported filing acknowledgement") && packet.contains("CARRIER-4321"));
            assertTrue(packet.contains("Insurer deadlines") && packet.contains("Notify your insurer of the claim by "+LocalDate.now().plusDays(1)+": done"));
            assertFalse(packet.contains("private extraction"));
            assertTrue(exported.getHeader("Cache-Control").contains("no-store"));
            assertTrue(exported.getHeader("Content-Disposition").contains(".txt"));
            mvc.perform(get(exportPath).header("Authorization","Bearer "+other)).andExpect(status().isNotFound());
            mvc.perform(get(exportPath).header("Authorization","Bearer "+token("admin"))).andExpect(status().isForbidden());
            request("GET",claim+"/summary",other,null,404);
            var medical=new InsurerCoverage.Verified("holder@example.test","MED","h-2","Health fixture","HEALTH",
                policy.from(),policy.until(),"Keep the hospital invoice.",List.of("Hospital record"),"Use the carrier portal.",
                Map.of("REIMBURSEMENT",List.of("Paid invoice"),"CASHLESS",List.of("Preauthorization form")),null);
            org.mockito.Mockito.when(partner.fetch(org.mockito.ArgumentMatchers.isNull(),org.mockito.ArgumentMatchers.isNull(),org.mockito.ArgumentMatchers.any())).thenReturn(medical);
            var healthId=request("POST","/coverage/link",customer,Map.of("insurer","fixture","policyNumber","MED","consentCode","temp"),200).get("id").asText();
            for(String kind:List.of("REIMBURSEMENT","CASHLESS")) {
                var healthCase=request("POST","/claims",customer,Map.of("policyId",healthId,"kind",kind,"incidentDate",LocalDate.now().toString(),"description","Hospital stay","amount",100),200).get("id").asText();
                var missing=request("GET","/claims/"+healthCase+"/summary",customer,null,200).path("missingDocuments");
                assertEquals(2,missing.size());
                assertEquals(medical.documentsByClaimType().get(kind).getFirst(),missing.get(1).asText());
                assertTrue(request("GET","/claims/"+healthCase+"/summary",customer,null,200).path("deadlines").isEmpty());
            }
            workspace();
            String otherTenant=register("holder");
            request("GET",claim+"/summary",otherTenant,null,404);
            request("PUT",acknowledgement,otherTenant,filed,404);
            mvc.perform(get(exportPath).header("Authorization","Bearer "+otherTenant)).andExpect(status().isNotFound());
            assertTrue(request("GET","/coverage/insurers",otherTenant,null,200).isEmpty());
            request("POST","/coverage/link",otherTenant,lookup,422);
        } finally {System.clearProperty(config);}
    }
    @Test void openapiAndFrontendRoutes()throws Exception {
        var result=mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn();
        var spec=json.readTree(result.getResponse().getContentAsByteArray());
        assertTrue(spec.path("paths").has("/api/v1/claims/{id}/transition"));
        java.nio.file.Files.writeString(java.nio.file.Path.of("target/openapi.json"),json.writerWithDefaultPrettyPrinter().writeValueAsString(spec));
    }
    @Test void rotationRevokesPreviousSession()throws Exception {
        workspace();
        var old=login(tenant,"admin");
        var refresh=Map.of("refreshToken",old.get("refreshToken").asText());
        var replacement=request("POST","/auth/refresh",null,refresh,200);
        request("POST","/auth/refresh",null,refresh,401);
        request("GET","/dashboard",old.get("accessToken").asText(),null,401);
        String active=replacement.get("accessToken").asText();
        request("POST","/auth/logout",active,null,200);
        request("GET","/dashboard",active,null,401);
    }
    @Test void subscriptionPeriodsAndTenantSuspension()throws Exception {
        String admin=workspace(),customer=register("billing-customer"),platform=login("platform","root").get("accessToken").asText();
        var tenants=request("GET","/tenants",platform,null,200);
        String id="";
        for (var row:tenants)if (tenant.equals(row.get("slug").asText()))id=row.get("id").asText();
        var plan=request("POST","/subscription-plans",platform,Map.of("code","PLAN_TEST","label","Billing fixture","monthly",100,"annual",1000),200);
        String endpoint="/tenants/"+id+"/invoice?planId="+plan.get("id").asText()+"&frequency=MONTHLY&start=2026-11-01";
        request("POST",endpoint,platform,null,200);
        request("POST",endpoint,platform,null,422);
        assertEquals(100,request("GET","/invoices",admin,null,200).get(0).get("amount").intValue());
        request("GET","/invoices",customer,null,403);
        request("PUT","/tenants/"+id+"?active=false&subscription=SUSPENDED",platform,null,200);
        request("GET","/dashboard",customer,null,401);
    }
    @Test void intakeRejectsUnsupportedFilesAndUnapprovedRating()throws Exception {
        assertThrows(IllegalArgumentException.class,()->Evidence.mime("executables are not evidence".getBytes()));
        workspace();
        String customer=register("customer");
        request("POST","/products",customer,Map.of(),403);
        request("GET","/employees",customer,null,403);
        request("GET","/audit",customer,null,403);
    }
    @Test void concurrentTenantDashboardsRemainScoped()throws Exception {
        String first=workspace(),second=workspace();
        String firstCustomer=register("isolated");
        var samples=new java.util.concurrent.ConcurrentLinkedQueue<Long>();
        var tasks=new ArrayList<java.util.concurrent.Callable<Void>>();
        for (int i=0;i<96;i++) {
            final int index=i;
            tasks.add(()-> {
                long start=System.nanoTime();
                if (index%3==0)assertTrue(request("GET","/customers",first,null,200).isEmpty());
                else if (index%3==1)assertEquals(1,request("GET","/customers",second,null,200).size());
                else assertEquals(0,request("GET","/dashboard",firstCustomer,null,200).get("Active policies").intValue());
                samples.add((System.nanoTime()-start)/1000000);
                return null;
            });
        }
        try (var pool=java.util.concurrent.Executors.newFixedThreadPool(8)) {
            for (var response:pool.invokeAll(tasks))response.get();
        }
        var sorted=samples.stream().sorted().toList();
        assertEquals(96,sorted.size());
        java.nio.file.Files.writeString(java.nio.file.Path.of("target/load-sample.txt"),"MockMvc / H2\nrequests=96 concurrency=8 failures=0 p50_ms="+sorted.get(47)+" p95_ms="+sorted.get(91)+" max_ms="+sorted.getLast()+"\n");
    }
    @Test void kycRequiresConsentAndScopedHumanReview()throws Exception {
        String other=workspace(),admin=workspace(),owner=register("kyc");
        var candidate=request("GET","/customers",admin,null,200).get(0).get("id").asText();
        var data=Objects.requireNonNull(getClass().getResourceAsStream("/invoice.pdf")).readAllBytes();
        var file=new MockMultipartFile("file","test.pdf","application/pdf",data);
        mvc.perform(multipart("/api/v1/profile/kyc/documents").file(file).param("kind","IDENTITY").header("Authorization","Bearer "+owner)).andExpect(status().isUnprocessableEntity());
        request("POST","/profile/consents",owner,Map.of("purpose","KYC","granted",true),200);
        var uploaded=mvc.perform(multipart("/api/v1/profile/kyc/documents").file(file).param("kind","IDENTITY").header("Authorization","Bearer "+owner)).andExpect(status().isOk()).andReturn();
        var id=json.readTree(uploaded.getResponse().getContentAsByteArray()).get("data").asText();
        request("GET","/kyc/documents/"+id,other,null,404);
        request("POST","/customers/"+candidate+"/kyc/review?approve=true",owner,Map.of("reason","unauthorized"),403);
        request("POST","/customers/"+candidate+"/kyc/review?approve=true",admin,Map.of("reason","Identity verified"),200);
        assertEquals("VERIFIED",request("GET","/customers/"+candidate+"/kyc",owner,null,200).at("/review/0/status").asText());
    }
    @ParameterizedTest @ValueSource(strings= {
        "MOTOR","HEALTH","CASHLESS"
    })
    void issueReviewAndSettle(String scenario)throws Exception {
        String vertical=scenario.equals("MOTOR")?"MOTOR":"HEALTH";
        String foreignAdmin=workspace(),foreign=register("outsider");
        String admin=workspace(),owner=register("owner"),peer=register("peer");
        String inspector=employee(admin,"INSPECTOR");
        for (String role:List.of("UNDERWRITER","FINANCE_OFFICER","CLAIMS_MANAGER"))employee(admin,role);
        var product=Map.ofEntries(Map.entry("code","TEST"),Map.entry("name","Integration fixture"),Map.entry("vertical",vertical),Map.entry("terms","Invoice required. Glass cover excluded."),Map.entry("coverage",100000),Map.entry("baseRate",500),Map.entry("percentRate",1),Map.entry("taxRate",10),Map.entry("minAge",0),Map.entry("maxAge",100),Map.entry("durationMonths",12));
        String pid=request("POST","/products",admin,product,200).get("id").asText();
        request("POST","/products/"+pid+"/knowledge",admin,Map.of("approved",true,"title","Policy wording","text","Ambulance cover follows the attached schedule."),200);
        request("PUT","/products/"+pid+"/checklist",admin,List.of("Invoice"),200);
        request("POST","/products/"+pid+"/publish",admin,null,200);
        assertEquals("Policy wording",request("POST","/products/"+pid+"/assistant",owner,Map.of("question","ambulance"),200).at("/sources/0/title").asText());
        if (scenario.equals("HEALTH")) {
            request("PUT","/settings",admin,Map.of("brandName","Test insurer","accent","#123456","aiEnabled",true),200);
            org.mockito.Mockito.when(model.available()).thenReturn(true);
            org.mockito.Mockito.when(model.model()).thenReturn("evaluation-fixture");
            org.mockito.Mockito.when(model.structured(org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.anyString(),org.mockito.ArgumentMatchers.any())).thenReturn(json.readTree("{\"indices\":[1,9000],\"answer\":\"fabricated fixture\"}"));
            var grounded=request("POST","/products/"+pid+"/assistant",owner,Map.of("question","Glass?","providerConsent",true),200);
            assertEquals("Glass cover excluded.",grounded.get("answer").asText());
            assertEquals(1,grounded.get("sources").size());
            request("POST","/products/"+pid+"/assistant",peer,Map.of("question","Follow up","conversationId",grounded.get("conversationId").asText()),404);
        }
        var profile=Map.of("address","Test street","nominee","Test nominee","consent",true);
        request("PUT","/profile",owner,profile,200);
        assertTrue(request("GET","/profile",owner,null,200).asText().contains("Test street"));
        assertTrue(request("GET","/profile",peer,null,200).isNull());
        var risk=Map.of("age",32,"members",1,"insuredValue",10000);
        var application=Map.of("risk",risk,"productId",pid);
        assertEquals(660,request("POST","/quotes",owner,application,200).get("total").intValue());
        assertEquals(1,request("POST","/recommendations?vertical="+vertical+"&budget=700",owner,risk,200).size());
        var question=Map.of("question","What about glass?");
        assertEquals(pid,request("POST","/products/"+pid+"/assistant",owner,question,200).at("/sources/0/productVersion").asText());
        request("POST","/products/"+pid+"/assistant",foreign,question,404);
        request("POST","/quotes",foreign,application,404);
        String requestKey=UUID.randomUUID().toString();
        String policy=null;
        for (int attempt=0;attempt<2;attempt++) {
            var applied=mvc.perform(post("/api/v1/policies").header("Authorization","Bearer "+owner).header("Idempotency-Key",requestKey).contentType("application/json").content(json.writeValueAsBytes(application))).andExpect(status().isOk()).andReturn();
            String returned=json.readTree(applied.getResponse().getContentAsByteArray()).at("/data/id").asText();
            if (policy==null)policy=returned;
            else assertEquals(policy,returned);
        }
        String uw=token("UNDERWRITER"),finance=token("FINANCE_OFFICER"),manager=token("CLAIMS_MANAGER");
        var reason=Map.of("reason","Manual review of test case completed");
        if (vertical.equals("MOTOR")) {
            String id=request("GET","/inspections",admin,null,200).get(0).get("id").asText(),path="/inspections/"+id;
            request("POST","/policies/"+policy+"/underwrite?approve=true",uw,reason,422);
            request("POST",path+"/assign?employee="+inspector,admin,null,200);
            String worker=token("INSPECTOR");
            request("POST",path+"/report",worker,reason,422);
            for (String view:List.of("FRONT","REAR","LEFT","RIGHT","DASHBOARD"))upload(path,view,worker,Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+nmWQAAAAASUVORK5CYII="),"image/png");
            request("POST",path+"/report",worker,reason,200);
        }
        request("POST","/policies/"+policy+"/underwrite?approve=true",uw,reason,200);
        if (scenario.equals("CASHLESS")) {
            String order="order_"+policy.replace("-","");
            org.mockito.Mockito.when(gatewayTransport.execute(org.mockito.ArgumentMatchers.any())).thenReturn(new PaymentTransport.Reply(200,json.writeValueAsString(Map.of("id",order,"amount",66000,"currency","INR"))));
            for(int attempt=0;attempt<2;attempt++)assertEquals(order,request("POST","/policies/"+policy+"/payment-order",owner,null,200).get("order_id").asText());
            org.mockito.Mockito.verify(gatewayTransport,org.mockito.Mockito.times(1)).execute(org.mockito.ArgumentMatchers.any());
            byte[] event=json.writeValueAsBytes(Map.of("event","payment.captured","payload",Map.of("payment",Map.of("entity",Map.of("currency","INR","status","captured","amount",66000,"id","pay_fixture","order_id",order)))));
            var mac=javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec("local-fixture-secret".getBytes(),"HmacSHA256"));
            mvc.perform(post("/api/v1/payments/webhook").contentType("application/json").content(event)).andExpect(status().isUnauthorized());
            String signature=HexFormat.of().formatHex(mac.doFinal(event));
            for (int i=0;i<2;i++)mvc.perform(post("/api/v1/payments/webhook").header("X-Razorpay-Signature",signature).contentType("application/json").content(event)).andExpect(status().isOk());
        } else {
            var receipt=Map.of("reason","fixture-"+policy);
            for (int i=0;i<2;i++)request("POST","/policies/"+policy+"/record-payment",finance,receipt,200);
        }
        assertEquals(1,request("GET","/payments",finance,null,200).size());
        var applicationClaim=Map.of("policyId",policy,"kind",scenario.equals("HEALTH")?"REIMBURSEMENT":scenario,"amount",75,"incidentDate",LocalDate.now().toString(),"description","Test incident");
        String claim;
        if(scenario.equals("MOTOR")){
            String draft="/claim-drafts/"+request("POST","/claim-drafts",owner,Map.of("policyId",policy),200).get("id").asText();
            request("POST",draft+"/submit",owner,null,422);request("PUT",draft,peer,applicationClaim,404);
            request("PUT",draft,owner,applicationClaim,200);claim=request("POST",draft+"/submit",owner,null,200).get("id").asText();
            assertEquals(claim,request("POST",draft+"/submit",owner,null,200).get("id").asText());
        }else claim=request("POST","/claims",owner,applicationClaim,200).get("id").asText();
        String path="/claims/"+claim;
        request("GET",path,peer,null,404);
        request("GET",path,foreignAdmin,null,404);
        request("POST",path+"/transition",owner,Map.of("status","APPROVED","reason","No permission","approvedAmount",75),403);
        for (String state:List.of("DOCUMENT_VERIFICATION","DOCUMENTS_REQUIRED"))request("POST",path+"/transition",manager,Map.of("status",state,"reason","Invoice review"),200);
        assertEquals("Invoice",request("GET",path+"/missing",owner,null,200).get(0).asText());
        upload(path,"Invoice",owner,Objects.requireNonNull(getClass().getResourceAsStream("/invoice.pdf")).readAllBytes(),"application/pdf");
        var doc=request("GET",path+"/documents",owner,null,200).get(0).get("id").asText();
        var extract=request("POST","/documents/"+doc+"/analyze",manager,null,200);
        assertEquals("TEST-12345",extract.at("/fields/Invoice Number").asText());
        var link=request("POST","/documents/"+doc+"/link",owner,null,200).get("url").asText();
        mvc.perform(get(link)).andExpect(status().isOk());
        mvc.perform(get(link.replace(doc,UUID.randomUUID().toString()))).andExpect(status().isUnauthorized());
        request("GET","/documents/"+doc+"/download",foreignAdmin,null,404);
        assertTrue(request("GET",path+"/missing",owner,null,200).isEmpty());
        request("POST",path+"/transition",owner,Map.of("status","DOCUMENT_VERIFICATION","reason","Uploaded invoice"),200);
        request("PUT","/permissions?role=CLAIMS_MANAGER&permission=claim.decide&enabled=false",admin,null,200);
        request("POST",path+"/transition",manager,Map.of("status","APPROVED","reason","Restricted authority","approvedAmount",75),403);
        request("PUT","/permissions?role=CLAIMS_MANAGER&permission=claim.decide&enabled=true",admin,null,200);
        for (String state:List.of("UNDER_REVIEW","APPROVED","SETTLEMENT_PENDING","SETTLED"))request("POST",path+"/transition",state.startsWith("SETT")?finance:manager,Map.of("status",state,"approvedAmount",75,"reason","Human recorded decision"),200);
        assertEquals(0,request("GET",path+"/summary",manager,null,200).get("missingDocuments").size());
        var caseHistory=request("GET",path+"/history",owner,null,200);
        assertEquals("Human recorded decision",caseHistory.get(caseHistory.size()-1).get("reason").asText());
        request("POST","/assessments/"+extract.get("assessmentId").asText()+"/review",manager,Map.of("outcome","CONFIRMED","reason","Compared to original invoice"),200);
        var renewal=request("POST","/policies/"+policy+"/renew",owner,risk,200);
        assertEquals(renewal,request("POST","/policies/"+policy+"/renew",owner,risk,200));
        assertEquals(1,request("GET","/dashboard",admin,null,200).get("Settled claims").intValue());
        assertEquals(1,request("GET","/reports",admin,null,200).get("monthlyPremium").size());
        assertTrue(request("GET","/notifications?page=0&size=1",owner,null,200).size()==1);
        assertEquals(0,request("GET",path+"/fraud",manager,null,200).get("reviewScore").intValue());
        assertEquals("SETTLED",request("GET",path,owner,null,200).get("status").asText());
        if(scenario.equals("CASHLESS")){
            var change=request("POST","/policies/"+policy+"/changes",owner,Map.of("kind","CANCELLATION","reason","Customer requested cancellation"),200);
            request("POST","/policy-changes/"+change.get("id").asText()+"/review?approve=true",uw,reason,200);
            var ref=request("POST","/policies/"+policy+"/refunds",finance,Map.of("amount",20,"reason","Approved cancellation refund"),200).asText();
            org.mockito.Mockito.when(gatewayTransport.execute(org.mockito.ArgumentMatchers.any())).thenReturn(new PaymentTransport.Reply(200,json.writeValueAsString(Map.of("id","rfnd_fixture","amount",2000,"status","processed","payment_id","pay_fixture"))));
            for(int attempt=0;attempt<2;attempt++)assertEquals("rfnd_fixture",request("POST","/refunds/"+ref+"/send",finance,null,200).asText());
            var sent=org.mockito.ArgumentCaptor.forClass(java.net.http.HttpRequest.class);
            org.mockito.Mockito.verify(gatewayTransport,org.mockito.Mockito.times(2)).execute(sent.capture());
            assertEquals(ref,sent.getValue().headers().firstValue("X-Refund-Idempotency").orElseThrow());
        }
        assertFalse(request("GET","/audit",admin,null,200).isEmpty());
    }
}
