import java.nio.file.*;
import java.time.Instant;
import java.util.Map;
import java.util.Random;

/** Local fixture generator. Never reads DB_URL, scanner credentials or production configuration. */
public class Demo {
    public static void main(String[] args) throws Exception {
        Path file = Files.createTempFile("waterfront-demo-", ".db");
        file.toFile().deleteOnExit();
        var config = Config.fromEnvironment(Map.of("DB_URL","jdbc:sqlite:" + file));
        try (var db = Database.connect(config)) {
            Database.initialize(db);
            var history = new ScanHistory(db);
            var random = new Random(23);
            try (var stmt = db.createStatement()) {
                stmt.execute("PRAGMA journal_mode=WAL");
                stmt.execute("PRAGMA synchronous=NORMAL");
            }
            var now = Instant.now();
            for (int n=1; n<=1250; n++) {
                String item = "I%06d".formatted(n);
                var time = now.minusSeconds(86400L * (10+random.nextInt(150)) + n);
                String box = "C%03d".formatted(1+random.nextInt(36));
                history.record(new ScanEvent("Garage",item,time),false,box);
                if (n%3==0 || n%5==0) {
                    long available = java.time.Duration.between(time,now).toDays();
                    time = time.plusSeconds(86400L * (1+random.nextInt((int)available-3)));
                    box = n%5==0 ? "CSOLD" : "C%03d".formatted(1+n%36);
                    history.record(new ScanEvent("Packing",item,time,ScanEvent.Source.HTTP),false,box);
                }
                if (n%25==0) {
                    time = time.plusSeconds(86400);
                    history.record(new ScanEvent("Packing",item,time),false,"CRETURN");
                    if (n%75!=0) {
                        time = time.plusSeconds(86400);
                        history.record(new ScanEvent("Packing",item,time),false,n%50==0?"CTRASH":"C009");
                    }
                }
                try (var update = db.prepareStatement("UPDATE inventory SET last_updated=? WHERE item_barcode=?")) {
                    update.setString(1,time.toString().substring(0,19).replace('T',' '));
                    update.setString(2,item);
                    update.executeUpdate();
                }
            }
            var processor = new BarcodeProcessor(db,config.prefixes());
            String[] sequence = {"I000087","C006","I000093","I000093","C021","I000154","CSOLD","I000261"};
            for (int i=0;i<sequence.length;i++) {
                processor.process(new ScanEvent("Garage",sequence[i],now.minusSeconds(8-i)));
            }
            try (var dashboard = new Dashboard(config,"127.0.0.1",Integer.parseInt(args[0]),args.length>1?args[1]:null,Analytics.load("analytics.example.yaml"))) {
                System.out.println("Waterfront demo http://127.0.0.1:"+dashboard.port()+"  "+file);
                for (int i=0;;i++) {
                    Thread.sleep(7000);
                    int station = (i/3)%3;
                    String barcode = switch(i%3) {
                        case 0 -> "C%03d".formatted(1+random.nextInt(36));
                        case 1 -> "I%06d".formatted(1251+i/3);
                        default -> "I%06d".formatted(300+random.nextInt(900));
                    };
                    processor.process(new ScanEvent(new String[]{"Garage","Packing","Studio"}[station],
                            barcode,Instant.now(),ScanEvent.Source.values()[station]));
                }
            }
        }
    }
}
