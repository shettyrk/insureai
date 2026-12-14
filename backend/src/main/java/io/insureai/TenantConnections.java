package io.insureai;

import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import java.sql.*;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.security.core.context.SecurityContextHolder;
@Configuration
class TenantConnections {
    @Bean(destroyMethod="close") HikariDataSource pool(DataSourceProperties properties) {
        return properties.initializeDataSourceBuilder().type(HikariDataSource.class).build();
    }
    @Bean @Primary DataSource tenantDataSource(HikariDataSource pool) {
        if (!pool.getJdbcUrl().startsWith("jdbc:postgresql:"))return new DelegatingDataSource(pool);
        return new DelegatingDataSource(pool) {
            @Override public Connection getConnection()throws SQLException {
                Connection conn=super.getConnection();
                var auth=SecurityContextHolder.getContext().getAuthentication();
                String tenant=auth!=null&&auth.getPrincipal() instanceof Actor a?a.tenant().toString():"";
                try (var stmt=conn.prepareStatement("select set_config('insureai.tenant',?,false)")) {
                    stmt.setString(1,tenant);
                    stmt.execute();
                    return conn;
                } catch (SQLException ex) {
                    conn.close();
                    throw ex;
                }
            }
        };
    }
}
