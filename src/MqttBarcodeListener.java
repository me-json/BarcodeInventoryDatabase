import com.google.gson.*;
import org.eclipse.paho.client.mqttv3.*;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

public final class MqttBarcodeListener {
    private static final Gson JSON = new GsonBuilder().setStrictness(Strictness.STRICT).create();
    private final BarcodeProcessor processor;

    public MqttBarcodeListener(BarcodeProcessor processor) {
        this.processor = processor;
    }

    static String barcode(String payload) {
        String text = payload.strip();
        if (text.startsWith("[") || text.startsWith("{") || text.startsWith("\"")) {
            try {
                JsonElement value = JSON.fromJson(text, JsonElement.class);
                if (value.isJsonObject()) value = value.getAsJsonObject().get("msg");
                if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) return null;
                text = value.getAsString().strip();
            } catch (JsonParseException invalid) {
                return null;
            }
        }
        return text.isEmpty() ? null : text;
    }

    void receive(String id, String payload) {
        receive(id, payload, null);
    }

    void receive(String id, String payload, String principal) {
        String code = barcode(payload);
        if (code != null && id != null && !id.isBlank()) {
            processor.process(new ScanEvent(id, code, Instant.now(), ScanEvent.Source.MQTT, principal));
        } else {
            org.slf4j.LoggerFactory.getLogger(MqttBarcodeListener.class).warn("Rejected malformed MQTT scan");
        }
    }

    AutoCloseable subscribe(Config config) throws MqttException {
        var client = new MqttClient("tcp://" + config.mqttHost() + ":" + config.mqttPort(),
                MqttClient.generateClientId(), new MemoryPersistence());
        var options = new MqttConnectOptions();
        options.setUserName(config.mqttUsername());
        options.setPassword(config.mqttPassword().toCharArray());
        options.setAutomaticReconnect(true);
        client.setCallback(new MqttCallbackExtended() {
            public void connectComplete(boolean reconnect, String uri) {
                if (!reconnect) return;
                try {
                    client.subscribe(config.topic(), 0);
                } catch (MqttException e) {
                    org.slf4j.LoggerFactory.getLogger(MqttBarcodeListener.class).error("MQTT resubscription failed", e);
                }
            }
            public void connectionLost(Throwable cause) {
                org.slf4j.LoggerFactory.getLogger(MqttBarcodeListener.class).warn("MQTT disconnected, reconnecting");
            }
            public void deliveryComplete(IMqttDeliveryToken token) {}
            public void messageArrived(String topic, MqttMessage message) {
                if (!message.isRetained()) receive(topic, new String(message.getPayload(), StandardCharsets.UTF_8));
            }
        });
        AutoCloseable stop = () -> {
            try {
                if (client.isConnected()) client.disconnect();
            } finally {
                client.close(true);
            }
        };
        try {
            client.connect(options);
            client.subscribe(config.topic(), 0);
            return stop;
        } catch (MqttException e) {
            client.close(true);
            throw e;
        }
    }
}
