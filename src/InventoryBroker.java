import io.moquette.broker.Server;
import io.moquette.broker.config.MemoryConfig;
import io.moquette.interception.AbstractInterceptHandler;
import io.moquette.interception.messages.InterceptPublishMessage;
import org.eclipse.paho.client.mqttv3.MqttTopic;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Properties;

public final class InventoryBroker extends AbstractInterceptHandler implements AutoCloseable {
    private final Server server = new Server();
    private final MqttBarcodeListener listener;
    private final String filter;

    public InventoryBroker(Config config, MqttBarcodeListener listener) throws IOException {
        this.listener = listener;
        filter = config.topic();
        Properties settings = new Properties();
        settings.setProperty("host", config.mqttHost());
        settings.setProperty("port", Integer.toString(config.mqttPort()));
        settings.setProperty("allow_anonymous", "false");
        settings.setProperty("telemetry_enabled", "false");
        settings.setProperty("persistence_enabled", "false");
        // Preserve publish order before handing messages to the scanner processor.
        settings.setProperty("intercept.thread_pool.size", "1");
        server.startServer(new MemoryConfig(settings), List.of(this), null,
                (clientId, username, password) -> {
                    String expected = username == null ? null : config.brokerUsers().get(username);
                    boolean accepted = expected != null && password != null && MessageDigest.isEqual(
                            expected.getBytes(StandardCharsets.UTF_8), password);
                    if (!accepted) LoggerFactory.getLogger(InventoryBroker.class).warn("MQTT authentication failed");
                    return accepted;
                }, null);
    }

    @Override public String getID() { return "inventory"; }

    @Override
    public void onPublish(InterceptPublishMessage message) {
        try {
            if (MqttTopic.isMatched(filter, message.getTopicName())) {
                listener.receive(message.getClientID(), message.getPayload().toString(StandardCharsets.UTF_8), message.getUsername());
            }
        } finally {
            super.onPublish(message); // Release Moquette's retained buffer.
        }
    }

    @Override
    public void onSessionLoopError(Throwable error) {
        LoggerFactory.getLogger(InventoryBroker.class).error("MQTT session failure", error);
    }

    int port() { return server.getPort(); }

    @Override public void close() { server.stopServer(); }
}
