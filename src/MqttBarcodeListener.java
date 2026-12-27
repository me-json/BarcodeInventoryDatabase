import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.IOException;

public class MqttBarcodeListener {
    private static final Logger log = LoggerFactory.getLogger(MqttBarcodeListener.class);
    private final BarcodeProcessor barcodeProcessor;
    private final String host;
    private final int port;
    private final String username;
    private final String password;

    public MqttBarcodeListener(BarcodeProcessor barcodeProcessor,
                               String host, int port,
                               String username, String password) {
        this.barcodeProcessor = barcodeProcessor;
        this.host = host;
        this.port = port;
        this.username = username;
        this.password = password;
    }

    public void start() throws IOException, InterruptedException {
        Process process = new ProcessBuilder(
                "mosquitto_sub",
                "-h", host,
                "-p", String.valueOf(port),
                "-u", username,
                "-P", password,
                "-t", "#",
                "-v"
        ).redirectError(ProcessBuilder.Redirect.INHERIT)
                .start();

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            reader.lines().forEach(line -> {
                int msgStart = line.indexOf("\"msg\":\"");
                if (msgStart < 0) return;
                msgStart += 7;
                int msgEnd = line.indexOf("\"", msgStart);
                if (msgEnd < 0) return;

                String barcode = line.substring(msgStart, msgEnd);
                log.debug("Received MQTT barcode");
                barcodeProcessor.processInput(barcode);
            });
            int status = process.waitFor();
            if (status != 0) {
                throw new IOException("MQTT subscriber exited with status " + status);
            }
            log.warn("MQTT subscriber stopped");
        } finally {
            process.destroy();
        }
    }
}
