package com.cinema.core.support;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Sơ đồ phòng mẫu dạng JSON (Map) cho test. */
public final class Layouts {

    private Layouts() {
    }

    public static Map<String, Object> seat(int row, int col, int span, String type, String label) {
        return Map.of("row", row, "col", col, "span", span, "type", type, "label", label, "broken", false);
    }

    public static Map<String, Object> layout(int rows, int cols, List<String> rowLabels, List<Map<String, Object>> seats) {
        return Map.of("rows", rows, "cols", cols, "rowLabels", rowLabels, "seats", seats);
    }

    /** Hàng A: 6 ghế thường; hàng B: 3 ghế đôi. */
    public static Map<String, Object> twoBySix() {
        List<Map<String, Object>> seats = new ArrayList<>();
        for (int c = 0; c < 6; c++) {
            seats.add(seat(0, c, 1, "NORMAL", "A" + (c + 1)));
        }
        for (int i = 0; i < 3; i++) {
            seats.add(seat(1, i * 2, 2, "COUPLE", "B" + (i + 1)));
        }
        return layout(2, 6, List.of("A", "B"), seats);
    }

    /** Phòng 3 (brief §12): 12 hàng × 18 cột, lối đi sau cột 4 và 14, E–H giữa là VIP, hàng L là ghế đôi. */
    public static Map<String, Object> sampleRoom3() {
        List<String> labels = List.of("A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L");
        List<Map<String, Object>> seats = new ArrayList<>();
        for (int r = 0; r < 11; r++) {
            int n = 1;
            for (int c = 0; c < 18; c++) {
                if (c == 4 || c == 13) {
                    continue;
                }
                boolean vip = r >= 4 && r <= 7 && c > 4 && c < 13;
                seats.add(seat(r, c, 1, vip ? "VIP" : "NORMAL", labels.get(r) + n++));
            }
        }
        for (int i = 0; i < 8; i++) {
            seats.add(seat(11, 1 + i * 2, 2, "COUPLE", "L" + (i + 1)));
        }
        return layout(12, 18, labels, seats);
    }

    public static Map<String, Object> withBroken(Map<String, Object> layout, String label) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> seats = new ArrayList<>((List<Map<String, Object>>) layout.get("seats"));
        for (int i = 0; i < seats.size(); i++) {
            if (label.equals(seats.get(i).get("label"))) {
                var s = new java.util.HashMap<>(seats.get(i));
                s.put("broken", true);
                seats.set(i, s);
            }
        }
        @SuppressWarnings("unchecked")
        List<String> rowLabels = (List<String>) layout.get("rowLabels");
        return layout((int) layout.get("rows"), (int) layout.get("cols"), rowLabels, seats);
    }
}
