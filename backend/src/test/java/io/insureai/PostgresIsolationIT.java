package io.insureai;

import java.sql.*;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import static org.junit.jupiter.api.Assertions.*;
class PostgresIsolationIT {
    @Test void sameConnectionCannotReadAnotherTenantsProducts()throws Exception {
        var image=DockerImageName.parse("pgvector/pgvector:0.8.1-pg16").asCompatibleSubstituteFor("postgres");
        try (var pg=new PostgreSQLContainer<>(image)) {
            pg.start();
            Flyway.configure().dataSource(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword()).locations("classpath:db/migration","classpath:db/vendor/postgresql").load().migrate();
            UUID first=UUID.randomUUID(),second=UUID.randomUUID();
            try (var conn=DriverManager.getConnection(pg.getJdbcUrl(),pg.getUsername(),pg.getPassword());
            var sql=conn.createStatement()) {
                sql.execute("create role portal nosuperuser nobypassrls");
                sql.execute("grant select,insert on product_versions to portal");
                for (UUID id:new UUID[] {
                    first,second
                }) {
                    sql.executeUpdate("insert into tenants(id,slug,name) values('"+id+"','"+id+"','fixture')");
                    sql.executeUpdate("insert into product_versions values(gen_random_uuid(),'"+id+"','fixture',1,'Fixture','HEALTH','PUBLISHED','Approved terms',1000,10,1,0,0,100,12,'[]')");
                }
                sql.execute("set role portal");
                for (UUID tenant:new UUID[] {
                    first,second
                }) {
                    sql.execute("select set_config('insureai.tenant','"+tenant+"',false)");
                    try (var rows=sql.executeQuery("select tenant_id from product_versions")) {
                        assertTrue(rows.next());
                        assertEquals(tenant,rows.getObject(1));
                        assertFalse(rows.next());
                    }
                }
                assertThrows(SQLException.class,()->sql.executeUpdate("insert into product_versions values(gen_random_uuid(),'"+first+"','foreign',1,'Fixture','HEALTH','DRAFT','terms',1000,1,1,0,0,100,12,'[]')"));
                sql.execute("select set_config('insureai.tenant','',false)");
                try (var rows=sql.executeQuery("select count(*) from product_versions")) {
                    rows.next();
                    assertEquals(0,rows.getInt(1));
                }
            }
        }
    }
}
