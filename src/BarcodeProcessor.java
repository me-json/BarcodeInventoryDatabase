import java.sql.*;

public class BarcodeProcessor {

    private String currentContainer;
    private Connection conn;

    public BarcodeProcessor(Connection conn) {
        this.conn = conn;
    }

    public void processInput(String input) {
        System.out.println("Processing: " + input);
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
                //BEEP!!!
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

    // Optional: method to remove item from container
    public void removeItemFromContainer(String itemBarcode) {
        try (PreparedStatement ps =
                     conn.prepareStatement(InventoryQueries.REMOVE_ITEM_FROM_CONTAINER)) {
            ps.setString(1, itemBarcode);
            ps.executeUpdate();
        } catch (SQLException e) {
            System.err.println("Error removing item: " + e.getMessage());
        }
    }

    // Optional: get what container an item is in
    public String getItemContainer(String itemBarcode) {
        try (PreparedStatement ps = conn.prepareStatement(InventoryQueries.GET_ITEM_CONTAINER)) {
            ps.setString(1, itemBarcode);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                return rs.getString("container_barcode");
            }
        } catch (SQLException e) {
            System.err.println("Error getting item container: " + e.getMessage());
        }
        return null;
    }
}