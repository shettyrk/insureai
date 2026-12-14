package io.insureai;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.*;
import com.nimbusds.jwt.*;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;
@Configuration
class Security {
    @Bean BCryptPasswordEncoder encoder() {
        return new BCryptPasswordEncoder(11);
    }
    @Bean SecurityFilterChain chain(HttpSecurity http,Identity auth)throws Exception {
        return http.csrf(c->c.disable()).sessionManagement(s->s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(a->a.requestMatchers("/api/v1/downloads/**","/ws/notifications","/api/v1/payments/webhook","/api/v1/auth/challenge","/api/v1/auth/confirm","/api/v1/auth/login","/api/v1/auth/register","/api/v1/auth/refresh","/actuator/health","/actuator/health/**","/swagger-ui/**","/swagger-ui.html","/v3/api-docs/**").permitAll().anyRequest().authenticated())
        .exceptionHandling(e->e.authenticationEntryPoint((req,res,ex)->res.sendError(401)))
        .addFilterBefore(new OncePerRequestFilter() {
            protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws ServletException,IOException {
                String h=req.getHeader("Authorization");
                if (h!=null && h.startsWith("Bearer ")) {
                    try {
                        var actor=auth.authenticate(h.substring(7));
                        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(actor,null,List.of()));
                    } catch (Exception e) {
                        res.sendError(401);
                        return;
                    }
                }
                chain.doFilter(req,res);
            }
        },UsernamePasswordAuthenticationFilter.class).build();
    }
    @Bean ApplicationRunner bootstrap(Identity auth,@Value("${BOOTSTRAP_EMAIL:}") String email,@Value("${BOOTSTRAP_PASSWORD:}") String password) {
        return args-> {
            if (!email.isBlank())auth.bootstrap(email,password);
        };
    }
}
@RestController
@RequestMapping("/api/v1")
class Identity {
    static final List<String> STAFF=List.of("TENANT_ADMIN","INSURANCE_AGENT","INSPECTOR","UNDERWRITER","CLAIMS_OFFICER","CLAIMS_MANAGER","FRAUD_INVESTIGATOR","FINANCE_OFFICER");
    final Delivery delivery;
    final Core c;
    final BCryptPasswordEncoder passwords;
    final byte[] signing;
    final SecureRandom random=new SecureRandom();
    Identity(Core c,Delivery delivery,BCryptPasswordEncoder passwords,@Value("${JWT_KEY}")String secret) {
        this.delivery=delivery;
        this.c=c;
        this.passwords=passwords;
        signing=Base64.getDecoder().decode(secret);
        Core.check(signing.length>=32,"JWT_KEY requires 32 bytes");
    }
    record Login(@NotBlank @Size(max=64) String workspace,@NotBlank @Email String email,@NotBlank @Size(max=72) String password) {
    }
    record Person(@NotBlank @Email @Size(max=254) String email,@NotBlank @Size(min=12,max=72) String password,@NotBlank @Size(max=150) String name) {
    }
    record Registration(@Pattern(regexp="[a-z0-9-]{2,64}") @NotNull String workspace,@Valid @NotNull Person person,boolean corporate) {
    }
    record NewTenant(@Pattern(regexp="[a-z0-9-]{2,64}") @NotNull String slug,@NotBlank @Size(max=150) String name,@Valid @NotNull Person admin) {
    }
    record Employee(@NotBlank String role,@Valid @NotNull Person person) {
    }
    record Refresh(@NotBlank @Size(max=128) String refreshToken) {
    }
    UUID add(UUID t,Person p,String role) {
        Core.check(p.password().getBytes(StandardCharsets.UTF_8).length<=72,"Password exceeds bcrypt limit");
        UUID id=UUID.randomUUID();
        c.db.update("insert into users(id,tenant_id,email,display_name,password_hash,role) values(?,?,?,?,?,?)",id,t,p.email().trim().toLowerCase(Locale.ROOT),p.name(),passwords.encode(p.password()),role);
        return id;
    }
    @Transactional public void bootstrap(String email,String password) {
        if (c.db.queryForObject("select count(*) from tenants where slug='platform'",Long.class)>0)return;
        Core.check(password.length()>=16,"Bootstrap password requires 16 characters");
        UUID t=UUID.randomUUID();
        c.db.update("insert into tenants(id,slug,name) values(?,'platform','InsureAI')",t);
        add(t,new Person(email,password,"Platform administrator"),"SUPER_ADMIN");
    }
    @NeedsPermission("tenant.manage") @PostMapping("/tenants") @Transactional public Result tenant(@Valid @RequestBody NewTenant p) {
        c.actor().require("SUPER_ADMIN");
        Core.check(!p.slug().equals("platform"),"Reserved workspace");
        UUID t=UUID.randomUUID();
        c.db.update("insert into tenants(id,slug,name,subscription_until) values(?,?,?,?)",t,p.slug(),p.name(),LocalDate.now(ZoneOffset.UTC).plusDays(14));
        add(t,p.admin(),"TENANT_ADMIN");
        c.audit(t,"TENANT_CREATED",p.slug());
        return Result.ok(Map.of("id",t));
    }
    @GetMapping("/tenants") Result tenants() {
        c.actor().require("SUPER_ADMIN","PLATFORM_SUPPORT");
        return Result.ok(c.db.queryForList("select id,name,slug,active,subscription,subscription_until from tenants where slug<>'platform' order by name"));
    }
    @NeedsPermission("tenant.manage") @PutMapping("/tenants/{id}") @Transactional public Result settings(@PathVariable UUID id,@RequestParam boolean active,@RequestParam String subscription) {
        c.actor().require("SUPER_ADMIN");
        Core.check(List.of("TRIAL","MONTHLY","ANNUAL","SUSPENDED").contains(subscription),"Invalid subscription");
        Core.check(c.db.update("update tenants set active=?,subscription=?,subscription_until=? where id=? and slug<>'platform'",active&&!subscription.equals("SUSPENDED"),subscription,LocalDate.now(ZoneOffset.UTC).plusDays(switch (subscription) {
            case "MONTHLY"->30;
            case "ANNUAL"->365;
            case "TRIAL"->14;
            default->0;
        }),id)==1,"Unknown tenant");
        if (!active||subscription.equals("SUSPENDED"))c.db.update("update refresh_tokens set revoked=true where user_id in (select id from users where tenant_id=?)",id);
        c.audit(id,"TENANT_UPDATED",subscription);
        return Result.ok(id);
    }
    @NeedsPermission("staff.manage") @PostMapping("/employees") @Transactional public Result employee(@Valid @RequestBody Employee p) {
        var a=c.actor();
        a.require("TENANT_ADMIN");
        Core.check(STAFF.contains(p.role()),"Unknown staff role");
        UUID id=add(a.tenant(),p.person(),p.role());
        c.audit(id,"EMPLOYEE_CREATED",p.role());
        return Result.ok(Map.of("id",id));
    }
    @GetMapping("/employees") Result employees() {
        var a=c.actor();
        a.require("TENANT_ADMIN","UNDERWRITER","CLAIMS_MANAGER");
        return Result.ok(c.db.queryForList("select id,display_name,role,active from users where tenant_id=? and role not in ('CUSTOMER','CORPORATE_CUSTOMER') order by display_name",a.tenant()));
    }
    @PostMapping("/auth/register") @Transactional public Result register(@Valid @RequestBody Registration p) {
        var t=c.one("select id from tenants where slug=? and active=true and slug<>'platform'",p.workspace());
        UUID id=add((UUID)t.get("id"),p.person(),p.corporate()?"CORPORATE_CUSTOMER":"CUSTOMER");
        return Result.ok(Map.of("id",id));
    }
    static ResponseStatusException denied() {
        return new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid credentials or session");
    }
    @PostMapping("/auth/login") @Transactional public Result login(@Valid @RequestBody Login p) {
        delivery.throttle(p.workspace(),p.email());
        var rows=c.db.queryForList("select u.* from users u join tenants t on t.id=u.tenant_id where t.slug=? and t.active=true and u.active=true and u.email=?",p.workspace(),p.email().trim().toLowerCase(Locale.ROOT));
        if (rows.isEmpty()||!passwords.matches(p.password(),rows.getFirst().get("password_hash").toString()))throw denied();
        return Result.ok(tokens(rows.getFirst()));
    }
    private Map<String,Object> tokens(Map<String,Object> u) {
        try {
            UUID session=UUID.randomUUID();
            byte[] bytes=new byte[48];
            random.nextBytes(bytes);
            String refresh=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
            Instant now=Instant.now();
            c.db.update("insert into refresh_tokens(id,user_id,digest,expires_at) values(?,?,?,?)",session,u.get("id"),hash(refresh),java.sql.Timestamp.from(now.plus(Duration.ofDays(7))));
            var claims=new JWTClaimsSet.Builder().issuer("insureai").subject(u.get("id").toString()).jwtID(session.toString()).issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(900))).build();
            var jwt=new SignedJWT(new JWSHeader(JWSAlgorithm.HS256),claims);
            jwt.sign(new MACSigner(signing));
            return Map.of("accessToken",jwt.serialize(),"refreshToken",refresh,"role",u.get("role"),"name",u.get("display_name"));
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }
    void sign(SignedJWT jwt)throws JOSEException {
        jwt.sign(new MACSigner(signing));
    }
    boolean verifySignature(SignedJWT jwt)throws JOSEException {
        return JWSAlgorithm.HS256.equals(jwt.getHeader().getAlgorithm())&&jwt.verify(new MACVerifier(signing));
    }
    String secureCode() {
        byte[] bytes=new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
    String hashPassword(String password) {
        return passwords.encode(password);
    }
    String hash(String s) {
        return Core.digest(s.getBytes(StandardCharsets.UTF_8));
    }
    Actor authenticate(String token)throws Exception {
        var jwt=SignedJWT.parse(token);
        var claims=jwt.getJWTClaimsSet();
        if (!JWSAlgorithm.HS256.equals(jwt.getHeader().getAlgorithm())||!jwt.verify(new MACVerifier(signing))||!"insureai".equals(claims.getIssuer())||!claims.getExpirationTime().after(new Date()))throw denied();
        UUID sid=UUID.fromString(claims.getJWTID());
        var u=c.one("select u.* from refresh_tokens r join users u on u.id=r.user_id join tenants t on t.id=u.tenant_id where r.id=? and u.id=? and r.revoked=false and r.expires_at>current_timestamp and u.active=true and t.active=true",sid,UUID.fromString(claims.getSubject()));
        return new Actor((UUID)u.get("id"),(UUID)u.get("tenant_id"),(String)u.get("role"),(String)u.get("display_name"),sid);
    }
    @PostMapping("/auth/refresh") @Transactional public Result refresh(@Valid @RequestBody Refresh p) {
        String h=hash(p.refreshToken());
        if (c.db.update("update refresh_tokens set revoked=true where digest=? and revoked=false and expires_at>current_timestamp",h)!=1)throw denied();
        var rows=c.db.queryForList("select u.* from refresh_tokens r join users u on u.id=r.user_id join tenants t on t.id=u.tenant_id where r.digest=? and u.active=true and t.active=true",h);
        if (rows.isEmpty())throw denied();
        return Result.ok(tokens(rows.getFirst()));
    }
    @PostMapping("/auth/logout") Result logout() {
        c.db.update("update refresh_tokens set revoked=true where id=?",c.actor().session());
        return Result.ok(true);
    }
}
