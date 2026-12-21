package com.brunosong.springai.sql;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SqlGuardTest {

    @Test
    void test() {
        String string = SqlGuard.bareName("\"customer\"");
        System.out.println(string);

    }
}