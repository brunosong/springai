package com.brunosong.springai.sql;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

@Configuration
public class ShopDbConfig {

    @Bean
    public JdbcTemplate readerJdbc(@Value("${shop.reader.url}") String url,
                                   @Value("${shop.reader.username}") String username,
                                   @Value("${shop.reader.password}") String password) {
        DriverManagerDataSource ds = new DriverManagerDataSource(url, username, password);
        return new JdbcTemplate(ds);
    }

}
