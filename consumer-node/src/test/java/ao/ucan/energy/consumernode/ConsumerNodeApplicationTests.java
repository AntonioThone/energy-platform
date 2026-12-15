package ao.ucan.energy.consumernode;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {"spring.kafka.bootstrap-servers=localhost:1", "spring.kafka.listener.auto-startup=false", "node.id=context-test", "spring.kafka.producer.properties.max.block.ms=500", "spring.datasource.url=jdbc:h2:mem:contextdb;DB_CLOSE_DELAY=-1", "sim.tick-ms=600000"})
class ConsumerNodeApplicationTests {

	@Test
	void contextLoads() {
	}

}
