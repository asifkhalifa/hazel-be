package com.hazelngrazel.app;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.hazelngrazel.app.d1.D1Client;

@SpringBootTest(properties = {
		"cloudflare.api-token=test-token",
		"cloudflare.d1.init-schema=false" })
class HazelNGrazelApplicationTests {

	// No network calls to Cloudflare in tests
	@MockitoBean
	private D1Client d1Client;

	@Test
	void contextLoads() {
	}

}
