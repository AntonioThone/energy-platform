package ao.ucan.energy.consumernode;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:contextdb;DB_CLOSE_DELAY=-1", "sim.tick-ms=600000"})
class ConsumerNodeApplicationTests {

	@Test
	void contextLoads() {
	}

}
