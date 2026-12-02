package app.owlcms.firmata.mqtt;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AbstractMQTTMonitorClientIdTest {

	@Test
	public void truncatesClientIdToMqttLimit() {
		String clientId = AbstractMQTTMonitor.buildMQTTClientId(
		        "config_config_b6a7bccae4114082a0e62cefcf6d0720");

		assertEquals(23, clientId.length());
		assertEquals("config_config_b6a7bccae", clientId);
	}

	@Test
	public void avoidsRepeatingConfigPrefix() {
		String parts = AbstractMQTTMonitor.joinClientIdParts(
		        "config", "config_b6a7bccae4114082a0e62cefcf6d0720");
		String clientId = AbstractMQTTMonitor.buildMQTTClientId(parts);

		assertEquals("config_b6a7bccae4114082", clientId);
	}

	@Test
	public void sanitizesUnsupportedCharacters() {
		String clientId = AbstractMQTTMonitor.buildMQTTClientId("FOP A/config.1");

		assertTrue(clientId.matches("[A-Za-z0-9_-]+"));
		assertEquals("fop_a_config_1", clientId);
	}
}
