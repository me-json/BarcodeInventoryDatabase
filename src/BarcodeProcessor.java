import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;

public class BarcodeProcessor {

    private String currentContainer;
    private Connection conn;

    public BarcodeProcessor(Connection conn) {
        this.conn = conn;
    }

    public void processInput(String input) {
        System.out.println("Processing: " + input);
        if (input == null || input.isBlank()) {
            System.out.println("Invalid Input");
            return;
        }
        switch (input.charAt(0)) {
            case 'C':
                currentContainer = input;
                System.out.println("Container selected: " + currentContainer);
                break;
            case 'I':
                if(currentContainer != null) {
                    moveItemToContainer(input, currentContainer);
                    System.out.println(input + " Moved To " + currentContainer);
                }
                else {
                    System.out.println("Select a container");
                }
                break;
            default:
                System.out.println("Invalid Input");
        }
    }

    private void moveItemToContainer(String itemBarcode, String containerBarcode) {
        try (PreparedStatement ps = conn.prepareStatement(InventoryQueries.MOVE_ITEM_TO_CONTAINER))
        {
            ps.setString(1, itemBarcode);
            ps.setString(2, containerBarcode);
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("Error moving item: " + e.getMessage());
            e.printStackTrace();
        }
    }
}
