import java.util.HashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.sql.Connection;
import java.sql.SQLException;

public class BarcodeProcessor {
    private static final Logger log = LoggerFactory.getLogger(BarcodeProcessor.class);

    public enum Result { SELECTED, ASSIGNED, INVALID, NO_CONTAINER, WRITE_FAILED }
    private record Station(ScanEvent.Source source, String id) {}

    private final Map<Station, String> selections = new HashMap<>();
    private final ScanHistory history;

    private final Config.Prefixes prefixes;

    public BarcodeProcessor(Connection conn, Config.Prefixes prefixes) {
        this.prefixes = prefixes;
        this.history = new ScanHistory(conn);
    }

    private enum BarcodeType { CONTAINER, ITEM, INVALID }

    private BarcodeType classifyBarcode(String barcode) {
        if (barcode == null || barcode.isBlank() || barcode.length() > 50
                || barcode.chars().anyMatch(Character::isISOControl)) {
            return BarcodeType.INVALID;
        }
        if (barcode.startsWith(prefixes.container())) return BarcodeType.CONTAINER;
        if (barcode.startsWith(prefixes.item())) return BarcodeType.ITEM;
        return BarcodeType.INVALID;
    }

    // Serialize selection changes and writes on the shared JDBC connection.
    public synchronized Result process(ScanEvent event) {
        String input = event.barcode();
        Station id = new Station(event.source(), event.scannerId());
        BarcodeType type = classifyBarcode(input);
        if (type == BarcodeType.INVALID) {
            log.warn("Invalid scan from {}", id);
            return Result.INVALID;
        }

        String target = type == BarcodeType.CONTAINER ? input : selections.get(id);
        try {
            var action = history.record(event, type == BarcodeType.CONTAINER, target);
            if (action == ScanHistory.Action.SELECTED) selections.put(id, input);
            log.info("Scan {} barcode={} action={} container={}", id, input, action, target);
            return switch (action) {
                case SELECTED -> Result.SELECTED;
                case NO_CONTAINER -> Result.NO_CONTAINER;
                case ASSIGNED, MOVED, CONFIRMED -> Result.ASSIGNED;
            };
        } catch (SQLException e) {
            log.error("Scan write failed for {} barcode={}", id, input, e);
            return Result.WRITE_FAILED;
        }
    }
}
