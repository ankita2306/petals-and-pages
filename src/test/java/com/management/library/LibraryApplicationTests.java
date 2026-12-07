package com.management.library;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
	"spring.datasource.url=jdbc:h2:mem:context;MODE=MySQL;DB_CLOSE_DELAY=-1",
	"store.demo=false"
})
class LibraryApplicationTests {

	@Test
	void contextLoads() {
	}

}
