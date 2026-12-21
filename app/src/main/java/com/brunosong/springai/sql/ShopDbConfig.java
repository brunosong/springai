package com.brunosong.springai.sql;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** 에이전트가 쓰는 읽기 전용 연결. 앱의 기본 DataSource(sa)와 따로 만든다. */
@Configuration
public class ShopDbConfig {

    @Bean
    public JdbcTemplate readerJdbc(@Value("${shop.reader.url}") String url,
                                   @Value("${shop.reader.username}") String username,
                                   @Value("${shop.reader.password}") String password) {
        DriverManagerDataSource ds = new DriverManagerDataSource(url, username, password);
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        jdbc.setMaxRows(SqlRunner.MAX_ROWS + 1);   // 한 번에 가져오는 줄 수 상한 (+1 은 "더 있나" 확인용)
        jdbc.setQueryTimeout(5);                   // 초. 오래 도는 쿼리를 끊는다
        return jdbc;
    }
}
