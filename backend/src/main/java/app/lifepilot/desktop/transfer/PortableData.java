package app.lifepilot.desktop.transfer;

import java.io.*;
import java.sql.*;
import java.time.*;
import java.util.*;

/** V001 allowlist. No archive value is ever interpreted as SQL or a table/column name. */
record PortableData(String subject, UUID origin, Instant created, String zone, String initiative, byte[] rows) {
    private record Table(String name, String columns, String order) {
        Table(String name, String columns) {
            this(name, columns, "id");
        }

        int width() {
            return columns.split(",").length;
        }

        String select() {
            return "SELECT " + columns.replace("request_key", "HEX(request_key)") + " FROM " + name + " ORDER BY "
                    + order;
        }

        String insert() {
            var params = Arrays.stream(columns.split(","))
                    .map(c -> c.equals("request_key") ? "UNHEX(?)" : "?")
                    .toList();
            return "INSERT INTO " + name + " (" + columns + ") VALUES (" + String.join(",", params) + ")";
        }
    }

    private static final List<Table> TABLES = List.of(
            new Table("goal", "id,title,archived_at"),
            new Table("recurrence_rule", "id,zone_name,starts_on,ends_on,weekdays,template"),
            new Table("skipped_day", "rule_id,original_day", "rule_id,original_day"),
            new Table(
                    "task",
                    "id,request_key,title,goal_id,parent_id,rule_id,original_day,state,due_at,fixed_start,fixed_end,suggested,reason,manual,created_at"),
            new Table("task_dependency", "prior_id,next_id", "prior_id,next_id"),
            new Table("daily_plan", "id,local_day,revision,is_current"),
            new Table("plan_item", "id,plan_id,task_id,position_no,start_at,end_at,estimated"),
            new Table("task_session", "id,task_id,start_at,end_at"),
            new Table("outcome", "id,task_id,decision,note,decided_at"),
            new Table("intervention", "id,task_id,kind,status,due_at,shown_at"),
            new Table("feedback", "prompt_id,response,replied_at", "prompt_id"));
    private static final int MAX_ROWS = 50000;

    byte[] encode() throws IOException {
        var buf = new ByteArrayOutputStream();
        var out = new DataOutputStream(buf);
        out.writeInt(1);
        out.writeUTF(subject);
        out.writeUTF(origin.toString());
        out.writeUTF(created.toString());
        out.writeUTF(zone);
        out.writeUTF(initiative);
        out.write(rows);
        return buf.toByteArray();
    }

    static PortableData decode(byte[] bytes, String owner) throws IOException {
        var in = new DataInputStream(new ByteArrayInputStream(bytes));
        if (in.readInt() != 1 || !in.readUTF().equals(owner)) throw new IOException();
        UUID origin = UUID.fromString(in.readUTF());
        var created = Instant.parse(in.readUTF());
        String zone = ZoneId.of(in.readUTF()).getId();
        String level = in.readUTF();
        if (!level.matches("L[0-3]")) throw new IOException();
        return new PortableData(owner, origin, created, zone, level, in.readAllBytes());
    }

    static byte[] snapshot(Connection c) throws Exception {
        var buf = new ByteArrayOutputStream();
        var out = new DataOutputStream(buf);
        int total = 0;
        for (var table : TABLES) {
            out.writeUTF(table.name());
            int count = 0;
            try (var s = c.createStatement(ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_READ_ONLY)) {
                s.setFetchSize(Integer.MIN_VALUE);
                try (var rs = s.executeQuery(table.select())) {
                    while (rs.next()) {
                        if (++total > MAX_ROWS) throw new IOException();
                        count++;
                        out.writeBoolean(true);
                        for (int i = 1; i <= table.width(); i++) {
                            String value = rs.getString(i);
                            out.writeBoolean(value != null);
                            if (value != null) out.writeUTF(value);
                        }
                        if (buf.size() > Archive.LIMIT) throw new IOException();
                    }
                }
            }
            out.writeBoolean(false);
            out.writeInt(count);
        }
        return buf.toByteArray();
    }

    static void clear(Connection c) throws SQLException {
        try (var s = c.createStatement()) {
            for (var table : TABLES.reversed()) {
                if (table.name().equals("task"))
                    s.executeUpdate("UPDATE task SET parent_id=NULL WHERE parent_id IS NOT NULL");
                s.executeUpdate("DELETE FROM " + table.name());
            }
        }
    }

    /** Reattach parents after every task exists. Keep constraints enabled, including during preview. */
    Map<String, Integer> load(Connection c) throws Exception {
        var counts = new LinkedHashMap<String, Integer>();
        var in = new DataInputStream(new ByteArrayInputStream(rows));
        int total = 0;
        for (var table : TABLES) {
            if (!in.readUTF().equals(table.name())) throw new IOException();
            int count = 0;
            boolean tasks = table.name().equals("task");
            try (var insert = c.prepareStatement(table.insert());
                    var parent = c.prepareStatement("UPDATE task SET parent_id=? WHERE id=?")) {
                while (in.readBoolean()) {
                    if (++total > MAX_ROWS) throw new IOException();
                    String id = null;
                    for (int i = 1; i <= table.width(); i++) {
                        String value = in.readBoolean() ? in.readUTF() : null;
                        if (i == 1) id = value;
                        if (tasks && i == 5 && value != null) {
                            parent.setString(1, value);
                            parent.setString(2, id);
                            parent.addBatch();
                            value = null;
                        }
                        insert.setString(i, value);
                    }
                    insert.addBatch();
                    if (++count % 128 == 0) insert.executeBatch();
                }
                insert.executeBatch();
                if (tasks) parent.executeBatch();
            }
            if (in.readInt() != count) throw new IOException();
            counts.put(table.name(), count);
        }
        if (in.read() != -1 || !Arrays.equals(rows, snapshot(c))) throw new IOException();
        return counts;
    }
}
