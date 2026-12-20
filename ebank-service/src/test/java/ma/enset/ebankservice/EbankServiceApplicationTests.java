package ma.enset.ebankservice;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "eureka.client.enabled=false")
class EbankServiceApplicationTests {

    @Test
    void contextLoads() {
    }

}
