import java.io.*;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/** Read-only interpretation of inventory and committed movements. */
final class Analytics {
    private static final String OTHER = "Ungrouped";
    private final Map<String,String> groups = new LinkedHashMap<>();
    private final Set<String> outcomes = new LinkedHashSet<>();

    static Analytics load(String file) {
        if (file == null) return null;
        try (var reader = Files.newBufferedReader(Path.of(file))) {
            return parse(reader);
        } catch (IOException | RuntimeException e) {
            org.slf4j.LoggerFactory.getLogger(Analytics.class)
                    .warn("Analytics disabled. Check ANALYTICS_FILE and group definitions ({})", e.getClass().getSimpleName());
            return null;
        }
    }

    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Invalid analytics configuration");
    }

    static Analytics parse(Reader input) {
        var options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setMaxAliasesForCollections(0);
        options.setCodePointLimit(65536);
        var root = (Map<?,?>) new Yaml(new SafeConstructor(options)).load(input);
        require(root.keySet().equals(Set.of("analytics")));
        return fromSettings((Map<?,?>)root.get("analytics"));
    }

    static Analytics fromSettings(Map<?,?> settings) {
        require(Set.of("enabled","container_groups").containsAll(settings.keySet()));
        if (Boolean.FALSE.equals(settings.get("enabled"))) return null;
        require(Boolean.TRUE.equals(settings.get("enabled")));
        var config = new Analytics();
        Set<String> names = new HashSet<>(Set.of(OTHER));
        for (Object entry : (List<?>)settings.get("container_groups")) {
            var group = (Map<?,?>)entry;
            require(Set.of("name","containers","outcome").containsAll(group.keySet()));
            String name = (String)group.get("name");
            require(!name.isBlank() && name.equals(name.strip()) && names.add(name));
            if (group.containsKey("outcome") && (Boolean)group.get("outcome")) config.outcomes.add(name);
            var boxes = (List<?>)group.get("containers");
            require(!boxes.isEmpty());
            for (Object value : boxes) {
                String box = (String)value;
                require(!box.isBlank() && box.equals(box.strip()) && box.length()<=50);
                require(config.groups.putIfAbsent(box,name)==null);
            }
        }
        return config;
    }

    private String group(String box) { return groups.getOrDefault(box,OTHER); }
    record Transition(String from, String to) {}
    record Outcome(String name, int entries, int timed, Double mean, List<Double> summary,
                   Map<String,Integer> months) {}
    record Report(Map<String,Integer> occupancy, Map<String,Integer> age,
                  Map<String,Integer> scans, Map<String,Integer> containers,
                  List<Map<String,Object>> transitions, List<Outcome> outcomes) {}

    private static final class Series {
        final Set<String> seen = new HashSet<>();
        final List<Double> days = new ArrayList<>();
        final Map<String,Integer> months = new TreeMap<>();

        Outcome summarize(String name) {
            Collections.sort(days);
            List<Double> summary = new ArrayList<>();
            if (!days.isEmpty()) {
                for (int i=0;i<=4;i++) {
                    double position = i * (days.size()-1) / 4.0;
                    int lo = (int)position;
                    double base = days.get(lo);
                    summary.add(base + (position-lo)*(days.get((int)Math.ceil(position))-base));
                }
            }
            return new Outcome(name,seen.size(),days.size(),
                    days.isEmpty()?null:days.stream().mapToDouble(Double::doubleValue).average().orElseThrow(),
                    summary, months);
        }
    }

    Report report(Connection db, Instant now) throws SQLException {
        var first = new HashMap<String,Instant>();
        var series = new LinkedHashMap<String,Series>();
        outcomes.forEach(name -> series.put(name,new Series()));
        var transitions = new LinkedHashMap<Transition,Integer>();
        var scans = new TreeMap<String,Integer>();
        try (var stmt = db.createStatement()) {
            if (Database.postgres(db)) stmt.setFetchSize(512);
            try (var rows = stmt.executeQuery("""
                    SELECT barcode, action, scanned_at, previous_container, new_container, transport
                    FROM scan_history ORDER BY event_id
                    """)) {
                while (rows.next()) {
                    scans.merge(rows.getString("transport"),1,Integer::sum);
                    String action = rows.getString("action");
                    String item = rows.getString("barcode");
                    if (action.equals("ASSIGNED")) {
                        first.putIfAbsent(item,Instant.parse(rows.getString("scanned_at")));
                        continue;
                    }
                    if (!action.equals("MOVED")) continue;
                    String from = group(rows.getString("previous_container"));
                    String to = group(rows.getString("new_container"));
                    if (from.equals(to)) continue;
                    transitions.merge(new Transition(from,to),1,Integer::sum);
                    Series s = series.get(to);
                    if (s == null || !s.seen.add(item)) continue;
                    Instant at = Instant.parse(rows.getString("scanned_at"));
                    s.months.merge(YearMonth.from(at.atZone(ZoneOffset.UTC)).toString(),1,Integer::sum);
                    Instant start = first.get(item);
                    if (start!=null && !at.isBefore(start))
                        s.days.add(Duration.between(start,at).toMillis()/86400000.0);
                }
            }
        }
        var occupancy = new LinkedHashMap<String,Integer>();
        groups.values().forEach(name -> occupancy.put(name,0));
        var containers = new TreeMap<String,Integer>();
        var age = new LinkedHashMap<String,Integer>();
        var bins = List.of("0–29 days","30–59 days","60–89 days","90–179 days","180+ days","Unknown");
        bins.forEach(label -> age.put(label,0));
        try (var stmt = db.createStatement();
             var rows = stmt.executeQuery("SELECT item_barcode, container_barcode FROM inventory")) {
            while (rows.next()) {
                String box = rows.getString(2);
                String name = group(box);
                occupancy.merge(name,1,Integer::sum);
                if (box!=null) containers.merge(box,1,Integer::sum);
                if (outcomes.contains(name)) continue;
                Instant start = first.get(rows.getString(1));
                long days = start==null || start.isAfter(now) ? -1 : Duration.between(start,now).toDays();
                int bin = days<0 ? 5 : days<30 ? 0 : days<60 ? 1 : days<90 ? 2 : days<180 ? 3 : 4;
                age.merge(bins.get(bin),1,Integer::sum);
            }
        }
        return new Report(occupancy,age,scans,containers,
                transitions.entrySet().stream().sorted(Map.Entry.<Transition,Integer>comparingByValue().reversed())
                    .map(e -> Map.<String,Object>of("from",e.getKey().from(),"to",e.getKey().to(),"count",e.getValue())).toList(),
                series.entrySet().stream().map(e -> e.getValue().summarize(e.getKey())).toList());
    }
}
