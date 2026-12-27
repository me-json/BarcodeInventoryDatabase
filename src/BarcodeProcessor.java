import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

public class BarcodeProcessor {
    private static final Logger log = LoggerFactory.getLogger(BarcodeProcessor.class);

    private String currentContainer;
    private Connection conn;

    public BarcodeProcessor(Connection conn) {
        this.conn = conn;
    }

    public void processInput(String input) {
        if (input == null || input.isBlank()) {
            log.warn("Ignoring invalid barcode");
            return;
        }
        switch (input.charAt(0)) {
            case 'C':
                currentContainer = input;
                log.info("Selected container {}", currentContainer);
                break;
            case 'I':
                if(currentContainer != null) {
                    moveItemToContainer(input, currentContainer);
                }
                else {
                    log.warn("Item ignored because no container is selected");
                }
                break;
            default:
                log.warn("Ignoring invalid barcode");
        }
    }

    private void moveItemToContainer(String itemBarcode, String containerBarcode) {
        try (PreparedStatement ps = conn.prepareStatement(InventoryQueries.MOVE_ITEM_TO_CONTAINER))
        {
            ps.setString(1, itemBarcode);
            ps.setString(2, containerBarcode);
            if (ps.executeUpdate() == 1) {
                log.info("Assigned item {} to container {}", itemBarcode, containerBarcode);
            } else {
                log.warn("No assignment written for item {}", itemBarcode);
            }
        } catch (SQLException e) {
            log.error("Assignment failed for item {} in container {}", itemBarcode, containerBarcode, e);
        }
    }
}
