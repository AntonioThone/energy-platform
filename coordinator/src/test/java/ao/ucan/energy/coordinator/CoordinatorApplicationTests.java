package ao.ucan.energy.coordinator;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {"spring.kafka.bootstrap-servers=localhost:1", "spring.kafka.listener.auto-startup=false", "node.id=context-test", "spring.kafka.producer.properties.max.block.ms=500"})
class CoordinatorApplicationTests {

	@Test
	void contextLoads() {
	}

}
