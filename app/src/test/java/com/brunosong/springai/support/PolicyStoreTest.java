package com.brunosong.springai.support;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@ActiveProfiles("local")
@SpringBootTest
class PolicyStoreTest {

    @Autowired
    PolicyStore policyStore;

    @Test
    void test() {
        List<PolicyStore.Section> 환불 =
                policyStore.search("환불");
        System.out.println(환불);
    }


}