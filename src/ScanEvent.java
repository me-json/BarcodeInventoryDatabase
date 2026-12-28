import java.time.Instant;

public record ScanEvent(String scannerId, String barcode, Instant timestamp, Source source, String principal) {
    public ScanEvent(String scannerId, String barcode, Instant timestamp, Source source) {
        this(scannerId, barcode, timestamp, source, null);
    }

    public enum Source { MQTT, HTTP, SERIAL }

    public ScanEvent(String scannerId, String barcode, Instant timestamp) {
        this(scannerId, barcode, timestamp, Source.MQTT);
    }

    public ScanEvent {
        if (scannerId == null || scannerId.isBlank()) {
            throw new IllegalArgumentException("Missing scanner identity");
        }
    }
}
