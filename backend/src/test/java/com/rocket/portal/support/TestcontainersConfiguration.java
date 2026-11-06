package com.rocket.portal.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * 테스트용 PostgreSQL + pgvector (운영과 같은 이미지). 테스트 동안만 떠 있다가 사라진다.
 * Spring 테스트 컨텍스트가 재사용되는 동안 컨테이너도 하나를 같이 쓴다. Flyway 가 V1, V2 를 적용한다.
 * 개발 DB(portal)는 건드리지 않는다. Docker 가 실행 중이어야 한다.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    public PostgreSQLContainer postgres() {
        return new PostgreSQLContainer(DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));
    }
}
