import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.IOException;

public class MqttBarcodeListener {
    private final BarcodeProcessor barcodeProcessor;
    private final String host;
    private final int port;
    private final String username;
    private final String password;
    private Process process;

    public MqttBarcodeListener(BarcodeProcessor barcodeProcessor,
                               String host, int port,
                               String username, String password) {
        this.barcodeProcessor = barcodeProcessor;
        this.host = host;
        this.port = port;
        this.username = username;
        this.password = password;
    }

    public void start() {
        try {
            // Start mosquitto_sub process
            process = new ProcessBuilder(
                    "mosquitto_sub",
                    "-h", host,
                    "-p", String.valueOf(port),
                    "-u", username,
                    "-P", password,
                    "-t", "#",
                    "-v"
            ).redirectErrorStream(true) // merge stdout & stderr
                    .start();

            // Event-like stream processing
            BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()));
            reader.lines().forEach(line -> {
                System.out.println("Input Received: " + line);
                int msgStart = line.indexOf("\"msg\":\"");
                if (msgStart < 0) return;
                msgStart += 7;
                int msgEnd = line.indexOf("\"", msgStart);
                if (msgEnd < 0) return;

                String barcode = line.substring(msgStart, msgEnd);
                System.out.println("Scanned: " + barcode);
                barcodeProcessor.processInput(barcode);
            });

        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public void stop() {
        if (process != null) {
            process.destroy();
        }
    }
}
