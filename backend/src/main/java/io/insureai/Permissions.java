package io.insureai;

import java.lang.annotation.*;
import java.util.*;
import jakarta.servlet.http.*;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.*;
import org.springframework.web.servlet.config.annotation.*;
import org.springframework.web.server.ResponseStatusException;
@Target(ElementType.METHOD) @Retention(RetentionPolicy.RUNTIME)
@interface NeedsPermission {
    String value();
}
@Component
class PermissionGuard implements HandlerInterceptor {
    final Core c;
    PermissionGuard(Core c) {
        this.c=c;
    }
    void check(String code) {
        var a=c.actor();
        long grants=c.db.queryForObject("select count(*) from role_permissions r where role_code=? and permission_code=? and not exists(select 1 from tenant_permission_denials d where d.tenant_id=? and d.role_code=r.role_code and d.permission_code=r.permission_code)",Long.class,a.role(),code,a.tenant());
        if (grants==0)throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Permission is unavailable");
    }
    public boolean preHandle(HttpServletRequest req,HttpServletResponse res,Object handler) {
        if (handler instanceof HandlerMethod method) {
            var annotation=method.getMethodAnnotation(NeedsPermission.class);
            if (annotation!=null)check(annotation.value());
        }
        return true;
    }
}
@Configuration
class PermissionRoutes implements WebMvcConfigurer {
    final PermissionGuard guard;
    PermissionRoutes(PermissionGuard guard) {
        this.guard=guard;
    }
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(guard).addPathPatterns("/api/v1/**");
    }
}
@RestController
@RequestMapping("/api/v1/permissions")
class Permissions {
    final Core c;
    Permissions(Core c) {
        this.c=c;
    }
    @GetMapping Result permissions() {
        var a=c.actor();
        a.require("TENANT_ADMIN");
        return Result.ok(c.db.queryForList("select r.role_code,r.permission_code,case when d.role_code is null then true else false end as enabled from role_permissions r left join tenant_permission_denials d on d.tenant_id=? and d.role_code=r.role_code and d.permission_code=r.permission_code where r.role_code not in ('SUPER_ADMIN','PLATFORM_SUPPORT') order by r.role_code,r.permission_code",a.tenant()));
    }
    @PutMapping @Transactional public Result edit(@RequestParam String role,@RequestParam String permission,@RequestParam boolean enabled) {
        var a=c.actor();
        a.require("TENANT_ADMIN");
        Core.check(!List.of("SUPER_ADMIN","PLATFORM_SUPPORT").contains(role),"Platform grant unavailable");
        c.one("select id from tenants where id=? for update",a.tenant());
        c.one("select role_code from role_permissions where role_code=? and permission_code=?",role,permission);
        c.db.update("delete from tenant_permission_denials where tenant_id=? and role_code=? and permission_code=?",a.tenant(),role,permission);
        if (!enabled)c.db.update("insert into tenant_permission_denials values(?,?,?)",a.tenant(),role,permission);
        c.audit(a.tenant(),"PERMISSION_CHANGED",role+" "+permission+" "+enabled);
        return Result.ok(true);
    }
}
