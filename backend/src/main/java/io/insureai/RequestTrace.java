package io.insureai;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.*;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
@Component
@Order(-200)
class RequestTrace extends OncePerRequestFilter {
    private static final Logger log=LoggerFactory.getLogger(RequestTrace.class);
    static UUID current() {
        String current=MDC.get("requestId");
        return current==null?UUID.randomUUID():UUID.fromString(current);
    }
    protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws ServletException,IOException {
        long start=System.nanoTime();
        String id=UUID.randomUUID().toString();
        MDC.put("requestId",id);
        res.setHeader("X-Request-Id",id);
        try {
            chain.doFilter(req,res);
        } finally {
            log.atDebug().addKeyValue("requestId",id).addKeyValue("method",req.getMethod()).addKeyValue("status",res.getStatus()).addKeyValue("durationMs",(System.nanoTime()-start)/1000000).log("HTTP request");
            MDC.remove("requestId");
        }
    }
}
