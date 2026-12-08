package com.cinema.core.cinema;

import com.cinema.common.domain.SeatType;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class RoomLayoutValidator {

    private RoomLayoutValidator() {
    }

    public static List<String> validate(RoomLayout layout) {
        List<String> errors = new ArrayList<>();
        if (layout == null) {
            return List.of("Thiếu sơ đồ phòng");
        }
        if (layout.rows() < 1 || layout.rows() > 30) {
            errors.add("Số hàng phải từ 1 đến 30");
        }
        if (layout.cols() < 1 || layout.cols() > 40) {
            errors.add("Số cột phải từ 1 đến 40");
        }
        if (layout.rowLabels() == null || layout.rowLabels().size() != layout.rows()) {
            errors.add("Số nhãn hàng phải bằng số hàng");
        }
        if (layout.seats() == null || layout.seats().isEmpty()) {
            errors.add("Phòng phải có ít nhất một ghế");
            return errors;
        }
        if (!errors.isEmpty()) {
            return errors;
        }
        boolean[][] used = new boolean[layout.rows()][layout.cols()];
        Set<String> labels = new HashSet<>();
        for (LayoutSeat s : layout.seats()) {
            String name = s.label() == null ? "?" : s.label();
            if (s.type() == null) {
                errors.add("Ghế " + name + " thiếu loại ghế");
                continue;
            }
            int expectedSpan = s.type() == SeatType.COUPLE ? 2 : 1;
            if (s.span() != expectedSpan) {
                errors.add("Ghế " + name + ": loại " + s.type() + " phải chiếm " + expectedSpan + " ô");
                continue;
            }
            if (s.row() < 0 || s.row() >= layout.rows() || s.col() < 0 || s.col() + s.span() > layout.cols()) {
                errors.add("Ghế " + name + " nằm ngoài lưới");
                continue;
            }
            for (int c = s.col(); c < s.col() + s.span(); c++) {
                if (used[s.row()][c]) {
                    errors.add("Ghế " + name + " chồng lên ghế khác");
                }
                used[s.row()][c] = true;
            }
            if (s.label() == null || s.label().isBlank()) {
                errors.add("Có ghế chưa đặt nhãn");
            } else if (!labels.add(s.label())) {
                errors.add("Nhãn ghế " + s.label() + " bị trùng");
            }
        }
        return errors;
    }
}
