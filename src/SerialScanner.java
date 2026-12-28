import com.fazecast.jSerialComm.SerialPort;
import com.fazecast.jSerialComm.SerialPortDataListener;
import com.fazecast.jSerialComm.SerialPortEvent;
import org.slf4j.LoggerFactory;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.function.Consumer;

final class SerialScanner implements AutoCloseable {
    private final SerialPort port;

    SerialScanner(InputConfig config, BarcodeProcessor processor) throws IOException {
        port = SerialPort.getCommPort(config.serialPort());
        port.setComPortParameters(config.baud(), 8, SerialPort.ONE_STOP_BIT, SerialPort.NO_PARITY);
        port.setFlowControl(SerialPort.FLOW_CONTROL_DISABLED);
        if (!port.openPort()) throw new IOException("Cannot open serial scanner " + config.serialPort());
        var lines = new Lines(code -> processor.process(new ScanEvent(
                config.serialPort(), code, Instant.now(), ScanEvent.Source.SERIAL)));
        boolean attached = port.addDataListener(new SerialPortDataListener() {
            public int getListeningEvents() {
                return SerialPort.LISTENING_EVENT_DATA_RECEIVED | SerialPort.LISTENING_EVENT_PORT_DISCONNECTED;
            }
            public void serialEvent(SerialPortEvent event) {
                if (event.getEventType() == SerialPort.LISTENING_EVENT_PORT_DISCONNECTED) {
                    LoggerFactory.getLogger(SerialScanner.class).error("Serial scanner disconnected. Reconnect and restart");
                } else {
                    lines.accept(event.getReceivedData());
                }
            }
        });
        if (!attached) {
            close();
            throw new IOException("Cannot attach serial scanner listener");
        }
    }

    // One read can contain part of a scan, several scans, or a split CRLF.
    static final class Lines {
        private final Consumer<String> sink;
        private final ByteBuffer buffer = ByteBuffer.allocate(256);
        private boolean overflow;

        Lines(Consumer<String> sink) { this.sink = sink; }

        void accept(byte[] bytes) {
            for (byte b : bytes) {
                if (b == '\r' || b == '\n') {
                    if (!overflow && buffer.position() > 0) {
                        try {
                            String code = StandardCharsets.UTF_8.newDecoder().decode(buffer.flip()).toString().strip();
                            if (!code.isEmpty()) sink.accept(code);
                        } catch (CharacterCodingException invalid) {
                            LoggerFactory.getLogger(SerialScanner.class).warn("Invalid serial encoding");
                        }
                    }
                    buffer.clear();
                    overflow = false;
                } else if (buffer.hasRemaining()) {
                    buffer.put(b);
                } else {
                    if (!overflow) LoggerFactory.getLogger(SerialScanner.class).warn("Oversized serial scan");
                    overflow = true;
                }
            }
        }
    }

    @Override public void close() {
        port.removeDataListener();
        port.closePort();
    }
}
