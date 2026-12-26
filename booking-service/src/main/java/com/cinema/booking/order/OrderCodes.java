package com.cinema.booking.order;

import com.cinema.common.crypto.Hashes;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

public final class OrderCodes {

    public static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    /** Mã đơn luôn 8 ký tự nên số thứ tự gõ thiếu gạch vẫn hiểu được. */
    private static final Pattern TYPED = Pattern.compile("^([A-Z0-9]{8})(?:[-–—]?(\\d{1,3}))?$");

    /** {@code ticketNo}: thứ tự vé trong đơn, từ 1; null là mã đơn. */
    public record Typed(String code, Integer ticketNo) {
    }

    private OrderCodes() {
    }

    public static String next() {
        return Hashes.randomCode(ALPHABET, 8);
    }

    /** Mã đơn hoặc mã vé người ta gõ tay, không phân biệt hoa thường và khoảng trắng. */
    public static Optional<Typed> parse(String text) {
        var m = TYPED.matcher(text == null ? "" : text.replaceAll("(?U)\\s", "").toUpperCase(Locale.ROOT));
        return m.matches() ? Optional.of(new Typed(m.group(1), m.group(2) == null ? null : Integer.valueOf(m.group(2)))) : Optional.empty();
    }
}
