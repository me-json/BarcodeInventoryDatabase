import java.sql.Connection;
import java.sql.SQLException;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;

final class ScanHistory {
    enum Action { SELECTED, NO_CONTAINER, ASSIGNED, MOVED, CONFIRMED }
    private static final DateTimeFormatter UTC = new DateTimeFormatterBuilder().appendInstant(3).toFormatter();
    private final Connection db;

    ScanHistory(Connection db) { this.db = db; }

    Action record(ScanEvent event, boolean selection, String target) throws SQLException {
        if (!db.getAutoCommit()) throw new SQLException("Scan requires a dedicated connection");
        db.setAutoCommit(false);
        try {
            String previous = null;
            Action action;
            if (selection) {
                action = Action.SELECTED;
            } else if (target == null) {
                action = Action.NO_CONTAINER;
            } else {
                previous = assign(event.barcode(), target);
                action = previous == null ? Action.ASSIGNED
                        : previous.equals(target) ? Action.CONFIRMED : Action.MOVED;
            }
            try (var insert = db.prepareStatement(InventoryQueries.RECORD_SCAN)) {
                insert.setString(1, UTC.format(event.timestamp()));
                insert.setString(2, event.scannerId());
                insert.setString(3, event.source().name());
                insert.setString(4, event.principal());
                insert.setString(5, event.barcode());
                insert.setString(6, action.name());
                insert.setString(7, previous);
                insert.setString(8, target);
                if (insert.executeUpdate() != 1) throw new SQLException("Missing history row");
            }
            db.commit();
            return action;
        } catch (SQLException | RuntimeException failure) {
            try {
                db.rollback();
            } catch (SQLException rollback) {
                failure.addSuppressed(rollback);
                db.close();
            }
            throw failure;
        } finally {
            if (!db.isClosed()) db.setAutoCommit(true);
        }
    }

    private String assign(String item, String target) throws SQLException {
        // Insert first to arbitrate first placement and acquire SQLite's writer lock.
        try (var insert = db.prepareStatement(InventoryQueries.INSERT_ITEM)) {
            insert.setString(1, item);
            insert.setString(2, target);
            if (insert.executeUpdate() == 1) return null;
        }

        String previous;
        String lock = Database.postgres(db) ? " FOR UPDATE" : "";
        try (var select = db.prepareStatement(InventoryQueries.FIND_CONTAINER + lock)) {
            select.setString(1, item);
            try (var row = select.executeQuery()) {
                if (!row.next()) throw new SQLException("Missing inventory row");
                previous = row.getString(1);
            }
        }
        try (var update = db.prepareStatement(InventoryQueries.UPDATE_ITEM)) {
            update.setString(1, target);
            update.setString(2, item);
            if (update.executeUpdate() != 1) throw new SQLException("Missing assignment");
        }
        return previous;
    }
}
