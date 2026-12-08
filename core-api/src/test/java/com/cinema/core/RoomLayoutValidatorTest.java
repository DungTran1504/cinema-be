package com.cinema.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.cinema.common.domain.SeatType;
import com.cinema.core.cinema.LayoutSeat;
import com.cinema.core.cinema.RoomLayout;
import com.cinema.core.cinema.RoomLayoutValidator;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class RoomLayoutValidatorTest {

    static LayoutSeat seat(int row, int col, int span, SeatType type, String label) {
        return new LayoutSeat(row, col, span, type, label, false);
    }

    static RoomLayout layoutWith(LayoutSeat... seats) {
        return new RoomLayout(2, 6, List.of("A", "B"), List.of(seats));
    }

    @Test
    void coupleSeatMustSpanTwo() {
        assertThat(RoomLayoutValidator.validate(layoutWith(seat(0, 0, 1, SeatType.COUPLE, "H1")))).anyMatch(e -> e.contains("COUPLE"));
    }

    @Test
    void overlappingSeatsRejected() {
        assertThat(RoomLayoutValidator.validate(layoutWith(seat(0, 0, 2, SeatType.COUPLE, "H1"), seat(0, 1, 1, SeatType.NORMAL, "H2"))))
                .isNotEmpty();
    }

    @Test
    void duplicateLabelRejected() {
        assertThat(RoomLayoutValidator.validate(layoutWith(seat(0, 0, 1, SeatType.NORMAL, "A1"), seat(0, 2, 1, SeatType.NORMAL, "A1"))))
                .isNotEmpty();
    }

    @Test
    void seatOutsideGridRejected() {
        assertThat(RoomLayoutValidator.validate(layoutWith(seat(0, 5, 2, SeatType.COUPLE, "A1")))).isNotEmpty();
    }

    @Test
    void rowLabelsMustMatchRows() {
        assertThat(RoomLayoutValidator.validate(new RoomLayout(3, 6, List.of("A", "B"), List.of(seat(0, 0, 1, SeatType.NORMAL, "A1")))))
                .isNotEmpty();
    }

    @Test
    void emptyRoomRejected() {
        assertThat(RoomLayoutValidator.validate(new RoomLayout(2, 6, List.of("A", "B"), List.of()))).isNotEmpty();
    }

    @Test
    void validTwelveByEighteenRoomPasses() {
        List<String> labels = List.of("A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L");
        List<LayoutSeat> seats = new ArrayList<>();
        for (int r = 0; r < 11; r++) {
            for (int c = 0; c < 18; c++) {
                if (c != 4 && c != 13) {
                    seats.add(seat(r, c, 1, SeatType.NORMAL, labels.get(r) + c));
                }
            }
        }
        for (int i = 0; i < 8; i++) {
            seats.add(seat(11, 1 + i * 2, 2, SeatType.COUPLE, "L" + i));
        }
        assertThat(RoomLayoutValidator.validate(new RoomLayout(12, 18, labels, seats))).isEmpty();
    }
}
