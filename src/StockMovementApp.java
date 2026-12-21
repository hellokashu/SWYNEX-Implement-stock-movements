import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class StockMovementApp {

    // Data model for a stock movement
    public record StockMovement(
            String movementId,
            String sku,
            String direction,
            Integer quantity,
            String warehouse
    ) {}

    // Data model for audit log entries
    public record AuditEntry(
            String movementId,
            String sku,
            String warehouse,
            String direction,
            String quantity,
            String status,
            int balanceAfter,
            String reason
    ) {}

    // Core Movement Service
    public static class MovementService {
        private final Map<String, Integer> balances = new TreeMap<>();
        private final List<AuditEntry> auditLog = new ArrayList<>();

        private String key(String sku, String warehouse) {
            return sku + "|" + warehouse;
        }

        public void seedBaseline(String sku, String warehouse, int initialQty) {
            if (initialQty < 0) {
                throw new IllegalArgumentException("Baseline quantity cannot be negative");
            }
            balances.put(key(sku, warehouse), initialQty);
        }

        public AuditEntry apply(StockMovement m) {
            if (m == null) {
                AuditEntry entry = new AuditEntry("UNKNOWN", "", "", "", "", "REJECTED", 0, "Null movement record");
                auditLog.add(entry);
                return entry;
            }

            // Explicit validation: do not silently replace missing values
            List<String> missing = new ArrayList<>();
            if (isBlank(m.movementId())) missing.add("movement_id");
            if (isBlank(m.sku())) missing.add("sku");
            if (isBlank(m.direction())) missing.add("direction");
            if (m.quantity() == null) missing.add("quantity");
            if (isBlank(m.warehouse())) missing.add("warehouse");

            String qtyStr = m.quantity() == null ? "MISSING" : String.valueOf(m.quantity());
            String k = (!isBlank(m.sku()) && !isBlank(m.warehouse())) ? key(m.sku(), m.warehouse()) : "";
            int current = k.isEmpty() ? 0 : balances.getOrDefault(k, 0);

            if (!missing.isEmpty()) {
                AuditEntry entry = new AuditEntry(
                        nullSafe(m.movementId()), nullSafe(m.sku()), nullSafe(m.warehouse()),
                        nullSafe(m.direction()), qtyStr, "REJECTED", current,
                        "Missing required field(s): " + String.join(", ", missing)
                );
                auditLog.add(entry);
                return entry;
            }

            if (m.quantity() <= 0) {
                AuditEntry entry = new AuditEntry(
                        m.movementId(), m.sku(), m.warehouse(), m.direction(), qtyStr,
                        "REJECTED", current, "Quantity must be a positive integer"
                );
                auditLog.add(entry);
                return entry;
            }

            String dir = m.direction().trim().toLowerCase(Locale.ROOT);
            if ("in".equals(dir)) {
                int updated = current + m.quantity();
                balances.put(k, updated);
                AuditEntry entry = new AuditEntry(
                        m.movementId(), m.sku(), m.warehouse(), dir, qtyStr,
                        "APPLIED", updated, "Inbound stock added"
                );
                auditLog.add(entry);
                return entry;
            } else if ("out".equals(dir)) {
                if (current - m.quantity() < 0) {
                    AuditEntry entry = new AuditEntry(
                            m.movementId(), m.sku(), m.warehouse(), dir, qtyStr,
                            "REJECTED", current,
                            "Insufficient stock: balance (" + current + ") < requested (" + m.quantity() + ")"
                    );
                    auditLog.add(entry);
                    return entry;
                }
                int updated = current - m.quantity();
                balances.put(k, updated);
                AuditEntry entry = new AuditEntry(
                        m.movementId(), m.sku(), m.warehouse(), dir, qtyStr,
                        "APPLIED", updated, "Outbound stock deducted"
                );
                auditLog.add(entry);
                return entry;
            } else {
                AuditEntry entry = new AuditEntry(
                        m.movementId(), m.sku(), m.warehouse(), m.direction(), qtyStr,
                        "REJECTED", current, "Invalid direction (expected 'in' or 'out')"
                );
                auditLog.add(entry);
                return entry;
            }
        }

        public Map<String, Integer> getBalances() {
            return Collections.unmodifiableMap(balances);
        }

        public List<AuditEntry> getAuditLog() {
            return Collections.unmodifiableList(auditLog);
        }

        private boolean isBlank(String s) {
            return s == null || s.trim().isEmpty();
        }

        private String nullSafe(String s) {
            return s == null ? "" : s;
        }
    }

    // Minimal JSON parser for mock-input.json
    public static List<StockMovement> parseJson(String json) {
        List<StockMovement> list = new ArrayList<>();
        Pattern objPattern = Pattern.compile("\\{([^}]+)\\}");
        Matcher objMatcher = objPattern.matcher(json);
        while (objMatcher.find()) {
            String block = objMatcher.group(1);
            String id = extractString(block, "movement_id");
            String sku = extractString(block, "sku");
            String dir = extractString(block, "direction");
            String wh = extractString(block, "warehouse");
            Integer qty = extractInt(block, "quantity");
            list.add(new StockMovement(id, sku, dir, qty, wh));
        }
        return list;
    }

    private static String extractString(String block, String field) {
        Matcher m = Pattern.compile("\"" + field + "\"\\s*:\\s*\"([^\"]*)\"").matcher(block);
        return m.find() ? m.group(1) : null;
    }

    private static Integer extractInt(String block, String field) {
        Matcher m = Pattern.compile("\"" + field + "\"\\s*:\\s*(-?\\d+)").matcher(block);
        return m.find() ? Integer.parseInt(m.group(1)) : null;
    }

    public static void writeOutputs(MovementService service, Path outDir) throws IOException {
        Files.createDirectories(outDir);

        StringBuilder balCsv = new StringBuilder("sku,warehouse,balance\n");
        for (Map.Entry<String, Integer> e : service.getBalances().entrySet()) {
            String[] parts = e.getKey().split("\\|");
            balCsv.append(parts[0]).append(",").append(parts[1]).append(",").append(e.getValue()).append("\n");
        }
        Files.writeString(outDir.resolve("inventory-balances.csv"), balCsv.toString());

        StringBuilder logCsv = new StringBuilder("movement_id,sku,warehouse,direction,quantity,status,balance_after,reason\n");
        for (AuditEntry a : service.getAuditLog()) {
            logCsv.append(String.join(",",
                    a.movementId(), a.sku(), a.warehouse(), a.direction(),
                    a.quantity(), a.status(), String.valueOf(a.balanceAfter()),
                    "\"" + a.reason() + "\""
            )).append("\n");
        }
        Files.writeString(outDir.resolve("movement-audit-log.csv"), logCsv.toString());
    }

    public static void main(String[] args) throws IOException {
        // 1. Run against provided mock-input.json (24 records)
        Path inputPath = Path.of(args.length > 0 ? args[0] : "data/mock-input.json");
        if (!Files.exists(inputPath)) {
            System.err.println("Input file not found: " + inputPath);
            System.exit(1);
        }

        String json = Files.readString(inputPath);
        List<StockMovement> movements = parseJson(json);

        MovementService service = new MovementService();
        for (StockMovement m : movements) {
            service.apply(m);
        }
        writeOutputs(service, Path.of("output"));

        long applied = service.getAuditLog().stream().filter(a -> a.status().equals("APPLIED")).count();
        long rejected = service.getAuditLog().stream().filter(a -> a.status().equals("REJECTED")).count();
        System.out.printf("Processed %d movements -> Applied: %d, Rejected: %d%n",
                movements.size(), applied, rejected);

        // 2. Built-in Validation Suite
        runValidationTests();
    }

    private static void runValidationTests() {
        System.out.println("\n--- Validation Test Results ---");

        // Test 1: Normal inbound + outbound case
        MovementService s1 = new MovementService();
        AuditEntry t1In = s1.apply(new StockMovement("MOVEMENT-0001", "SKU-001", "in", 11, "WH-B"));
        AuditEntry t1Out = s1.apply(new StockMovement("MOVEMENT-0009", "SKU-001", "out", 1, "WH-B"));
        System.out.printf("TC-01 Normal (in 11, out 1): status=%s/%s, balance_after=%d (expected 10)%n",
                t1In.status(), t1Out.status(), t1Out.balanceAfter());

        // Test 2: Missing/empty input case
        MovementService s2 = new MovementService();
        AuditEntry t2 = s2.apply(new StockMovement("TEST-EMPTY-01", "SKU-009", "in", null, ""));
        System.out.printf("TC-02 Missing fields: status=%s, reason=%s%n", t2.status(), t2.reason());

        // Test 3: Constraint violation (negative balance attempt)
        MovementService s3 = new MovementService();
        AuditEntry t3 = s3.apply(new StockMovement("MOVEMENT-0002", "SKU-002", "out", 9, "WH-A"));
        System.out.printf("TC-03 Negative balance block: status=%s, balance_after=%d, reason=%s%n",
                t3.status(), t3.balanceAfter(), t3.reason());

        // Test 4: Invalid direction constraint violation
        MovementService s4 = new MovementService();
        AuditEntry t4 = s4.apply(new StockMovement("TEST-DIR-01", "SKU-001", "transfer", 5, "WH-A"));
        System.out.printf("TC-04 Invalid direction: status=%s, reason=%s%n", t4.status(), t4.reason());
    }
}
