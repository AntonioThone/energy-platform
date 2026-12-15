package ao.ucan.energy.central;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:centraltest;DB_CLOSE_DELAY=-1", "sim.tick-ms=600000"})
class CentralApplicationTests {

	@Test
	void contextLoads() {
	}

}
