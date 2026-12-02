package app.owlcms.firmata.mqtt;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import org.eclipse.paho.client.mqttv3.IMqttActionListener;
import org.eclipse.paho.client.mqttv3.IMqttToken;
import org.eclipse.paho.client.mqttv3.MqttAsyncClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.MqttPersistenceException;
import org.eclipse.paho.client.mqttv3.MqttSecurityException;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.slf4j.LoggerFactory;

import app.owlcms.firmata.data.MQTTConfig;  // Update import to use data package version
import app.owlcms.firmata.ui.Main;
import app.owlcms.firmata.utils.WebSocketProtocol;
import ch.qos.logback.classic.Logger;

public abstract class AbstractMQTTMonitor {

	protected MqttAsyncClient client;
	protected String password;
	protected String userName;
	private boolean closed;
	private Logger logger = (Logger) LoggerFactory.getLogger(AbstractMQTTMonitor.class);
	private String name;
	private String subscription;
	// Store the clientId and brokerUri for logging since we need it in multiple places
	protected String clientId;
	protected String brokerUri;
	// prevent multiple concurrent starts
	private volatile boolean startedFlag = false;

	public void close() {
		if (client == null) {
			setClosed(true);
			return;
		}
		try {
			setClosed(true);
			client.disconnect();
			client.close();
			startedFlag = false;
		} catch (MqttException e) {
			logger.error("cannot close client {}", e.getMessage());
		}
	}

	public boolean connectionLoop(MqttAsyncClient mqttAsyncClient) throws MqttSecurityException {
		//logger.debug("connection loop {}", LoggerUtils.stackTrace());
		int attempt = 0;
		setClosed(false);
		long backoffMs = 500L; // start with 500ms
		final long MAX_BACKOFF_MS = 30_000L; // cap at 30s
		while (!mqttAsyncClient.isConnected() && !isClosed()) {
			try {
				// doConnect will generate a new client Id, and wait for completion
				doConnect();
				// reset backoff on success
				backoffMs = 500L;
			} catch (MqttSecurityException e) {
				// Security exceptions (bad credentials or "Already connected" = auth failure)
				// should not be retried - log and immediately rethrow
				logger.error("MQTT security exception - aborting connection: {}", e.getMessage(), e);
				throw e;
			} catch (Exception e) {
				if (attempt == 0) {
					logger.error("{}", e.getMessage(),
							e.getCause() != null ? e.getCause().getMessage() : e);
				} else {
					logger.debug("connection attempt {} failed: {}", attempt, e.getMessage());
				}
				// sleep with backoff before retrying
				sleep((int) backoffMs);
				backoffMs = Math.min(MAX_BACKOFF_MS, backoffMs * 2);
			}
			attempt++;
		}
		return mqttAsyncClient.isConnected();
	}

	public MqttAsyncClient createMQTTClient(String fopName) throws MqttException {
		String server = MQTTConfig.getCurrent().getMqttServer();
		server = (server != null ? server : "127.0.0.1");
		String port = MQTTConfig.getCurrent().getMqttPort();
		port = (port != null ? port : "1883");
		// Decide broker URI based on port rules (ws/wss for websocket ports, mqtt -> tcp)
		String proto = WebSocketProtocol.selectProtocol(port);
		String brokerUri;
		if ("ws".equals(proto) || "wss".equals(proto)) {
			brokerUri = WebSocketProtocol.buildUrl(server, port);
		} else {
			// plain MQTT over TCP (Paho expects tcp:// or ssl:// for non-websocket transports)
			brokerUri = "tcp://" + server + ":" + port;
		}
		Main.getStartupLogger().info("connecting to MQTT {}", brokerUri);

		// MQTT 3.1.1 brokers commonly enforce the 23-character client-id limit.
		// Build the complete id first, then sanitize and truncate it.
		String devicePart = sanitizeClientIdPart(getDeviceIdentifier());
		String fopPart = sanitizeClientIdPart(fopName);
		String genClientId = buildMQTTClientId(joinClientIdParts(fopPart, devicePart));
		client = new MqttAsyncClient(brokerUri,
		        genClientId, // ClientId
		        new MemoryPersistence()); // Persistence

		// Log where the client was created from (caller hint)
		StackTraceElement[] st = Thread.currentThread().getStackTrace();
		String caller = st.length > 3 ? st[3].toString() : "(unknown)";
		logger.info("Created MQTT client {} for fop='{}' (caller={})", genClientId, fopName, caller);
		return client;
	}

	/**
	 * Turn a device identifier into a small parseable token safe for MQTT client IDs.
	 * Replaces non-alphanumeric characters with '_' and lower-cases the result.
	 */
	private static String sanitizeClientIdPart(String raw) {
		if (raw == null) {
			return "unknown_device";
		}
		// Replace any character that is not a letter, number, dash or underscore
		String cleaned = raw.replaceAll("[^A-Za-z0-9_-]+", "_").toLowerCase();
		// Trim leading/trailing underscores
		cleaned = cleaned.replaceAll("^_+|_+$", "");
		if (cleaned.isEmpty()) {
			return "device";
		}
		return cleaned;
	}

	static String buildMQTTClientId(String raw) {
		String cleaned = sanitizeClientIdPart(raw);
		if (cleaned.length() > 23) {
			cleaned = cleaned.substring(0, 23);
		}
		return cleaned;
	}

	static String joinClientIdParts(String fopPart, String devicePart) {
		String repeatedPrefix = fopPart + "_";
		return devicePart.startsWith(repeatedPrefix) ? devicePart : repeatedPrefix + devicePart;
	}
	
	public void doConnect() throws MqttSecurityException, MqttException {
		userName = MQTTConfig.getCurrent().getMqttUsername();
		password = MQTTConfig.getCurrent().getMqttPassword();
		MqttConnectOptions connOpts = setupMQTTClient(userName, password);
		try {
			String cid = client != null ? client.getClientId() : "(null)";
			String uri = client != null ? client.getServerURI() : "(null)";
			logger.info("Attempting MQTT connect: clientId={} serverURI={}", cid, uri);
			client.connect(connOpts).waitForCompletion();
			logger.info("MQTT connected: clientId={} serverURI={}", cid, uri);
		} catch (MqttSecurityException mse) {
			// Real security exception from Paho (bad credentials)
			logger.error("MQTT security exception (bad credentials): {}", mse.getMessage());
			throw mse;
		} catch (MqttException me) {
			// "Already connected" typically indicates authentication failure with WebSocket
			// Check both the exception message and cause message
			String fullMessage = me.toString();
			Throwable cause = me.getCause();
			if (cause != null) {
				fullMessage += " | " + cause.toString();
			}
			
			if (fullMessage.contains("Already connected")) {
				logger.error("Connection already in progress or failed auth - treating as security error: {}", fullMessage);
				throw new MqttSecurityException(4); // Code 4 = connection lost (repurposed for auth failure)
			}
			logger.error("MQTT connect failed for client {}: {}", client != null ? client.getClientId() : "(null)", me.toString());
			logger.debug("MQTT connect exception", me);
			throw me;
		}
		
		// The session is clean, so every connection starts without subscriptions and must subscribe again.
		subscribe(getSubscription());
	}

	/**
	 * Get device identifier for logging purposes.
	 * @return String identifying the device being monitored
	 */
	protected String getDeviceIdentifier() {
	    return "ConfigMonitor";
	}

	protected void doConnect(String... topics) throws MqttException, MqttSecurityException {
		try {
			userName = MQTTConfig.getCurrent().getMqttUsername();
			password = MQTTConfig.getCurrent().getMqttPassword();
			MqttConnectOptions connOpts = setupMQTTClient(userName, password);
			
			// Store client ID and broker URI for logging purposes
			clientId = client.getClientId();
			brokerUri = client.getServerURI();
			
			client.connect(connOpts).waitForCompletion();
		} catch (MqttException e) {
			logger.error("failed MQTT connect {}", e.getMessage());
			throw e;
		}
		for (String topic : topics) {
			subscribe(topic);
		}
	}

	private void subscribe(String topic) throws MqttException {
		MqttAsyncClient subscriber = client;
		String id = subscriber.getClientId();
		String uri = subscriber.getCurrentServerURI();
		String monitor = getName() + " [" + getDeviceIdentifier() + "]";
		try {
			subscriber.subscribe(topic, 0, null, new IMqttActionListener() {
				@Override
				public void onSuccess(IMqttToken token) {
					// Paho also calls onSuccess for a SUBACK that refuses the topic.
					int[] grants = token.getGrantedQos();
					if (grants.length == 1 && grants[0] == 0) {
						logger.info("Monitor {} subscribed to {} at {} (client {}, QoS 0)", monitor, topic, uri, id);
					} else if (grants.length == 1 && grants[0] == MqttException.REASON_CODE_SUBSCRIBE_FAILED) {
						logger.error("MQTT broker {} refused subscription to {} for monitor {} (client {}); not retrying", uri, topic,
								monitor, id);
					} else {
						logger.error("Unexpected MQTT SUBACK {} for topic {} at {} for monitor {} (client {})",
								Arrays.toString(grants), topic, uri, monitor, id);
					}
				}

				@Override
				public void onFailure(IMqttToken token, Throwable cause) {
					logger.error("MQTT subscription failed for topic {} at {} for monitor {} (client {})", topic, uri, monitor, id,
							cause);
				}
			});
		} catch (MqttException e) {
			logger.error("Could not request MQTT subscription to {} at {} for monitor {} (client {})", topic, uri, monitor, id,
					e);
			throw e;
		}
	}

	/**
	 * Gets device information for logging purposes.
	 * Subclasses should override this to provide specific device information.
	 * @return String representing the device being monitored
	 */
	protected String getDeviceInfo() {
	    // Default implementation
	    return "Server Config";
	}

	public String getName() {
		return name;
	}

	public String getSubscription() {
		return subscription;
	}
	
	public boolean isConnected() {
		return client!= null && client.isConnected();
	}


	public void publishMqttMessage(String topic, String message) throws MqttException, MqttPersistenceException {
		MqttMessage message2 = new MqttMessage(message.getBytes(StandardCharsets.UTF_8));
		client.publish(topic, message2);
	}

	public void quickCheckConnection() throws NumberFormatException, IOException {
		try (Socket socket = new Socket()) {
			int portNum = 0;
			try {
				portNum = Integer.parseInt(MQTTConfig.getCurrent().getMqttPort());
			} catch (NumberFormatException e) {
				throw new NumberFormatException("Port Number must be a number: "+ MQTTConfig.getCurrent().getMqttPort());
			}
			try {
				socket.connect(new InetSocketAddress(
						MQTTConfig.getCurrent().getMqttServer(),
				        portNum), 
						2000);
			} catch (IOException e) {
				logger.error("{}",e.getLocalizedMessage());
				throw e;
			}
		}
	}

	public synchronized void setClosed(boolean b) {
		this.closed = b;
	}

	public void setName(String name) {
		this.name = name;
	}

	public void setSubscription(String subscription) {
		this.subscription = subscription;
	}

	public synchronized void start(String fopName) throws MqttSecurityException {
		if (startedFlag) {
			logger.debug("start() called but monitor already started for fop='{}'", fopName);
			return;
		}
		String mqttServer = MQTTConfig.getCurrent().getMqttServer();
		if (mqttServer == null || mqttServer.isBlank()) {
			logger.info("no MQTT server configured, skipping");
			return;
		}

		// Mark as started to prevent concurrent start attempts creating multiple clients
		startedFlag = true;
		try {
			logger.info("Starting MQTT monitor for fop='{}'", fopName);
			client = createMQTTClient(fopName);
			connectionLoop(client);
		} catch (MqttSecurityException e) {
			// Rethrow security exceptions immediately - don't retry
			logger.error("MQTT security exception for fop='{}': {}", fopName, e.getMessage());
			startedFlag = false;
			throw e;
		} catch (MqttException e) {
			logger.error("cannot initialize MQTT: {}", e);
			// allow retries in future start attempts
			startedFlag = false;
		} catch (Throwable t) {
			logger.error("unexpected error while starting MQTT monitor: {}", t.toString());
			startedFlag = false;
		}
	}
	
	public void stop() {
		try {
			client.disconnect();
			client.close();
			startedFlag = false;
		} catch (MqttException e) {
			logger.error("cannot close: {}", e);
		}
	}

	protected MqttConnectOptions setUpConnectionOptions(String username, String password) {
		MqttConnectOptions connOpts = new MqttConnectOptions();
		connOpts.setCleanSession(true);
		if (username != null) {
			connOpts.setUserName(username);
		}
		if (password != null) {
			connOpts.setPassword(password.toCharArray());
		}
		connOpts.setCleanSession(true);
		// Use sane MQTT connection defaults
		connOpts.setKeepAliveInterval(60); // seconds
		connOpts.setConnectionTimeout(30); // seconds for TCP connect
		// connectionLoop is the only reconnection mechanism: it subscribes again after connecting. Paho's own
		// automatic reconnection would reconnect without subscribing (clean session) and could win the race.
		connOpts.setAutomaticReconnect(false);
		logger.debug("MQTT connect options: keepAlive={}s, timeout={}s, autoReconnect={}",
				connOpts.getKeepAliveInterval(), connOpts.getConnectionTimeout(), false);
		return connOpts;
	}

	protected abstract MqttConnectOptions setupMQTTClient(String userName2, String password2);

	private synchronized boolean isClosed() {
		return this.closed;
	}

	private void sleep(int ms) {
		try {
			Thread.sleep(ms);
		} catch (InterruptedException e) {
		}
	}

}
