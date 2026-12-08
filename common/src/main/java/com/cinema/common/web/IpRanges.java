package com.cinema.common.web;

import java.math.BigInteger;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

/** Tập dải CIDR; chỉ nhận địa chỉ IP dạng chữ số (không bao giờ tra DNS). */
public final class IpRanges {

    public static final List<String> PRIVATE = List.of("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "127.0.0.0/8",
            "169.254.0.0/16", "::1/128", "fc00::/7");

    private static final Pattern IPV4 = Pattern.compile("^\\d{1,3}(\\.\\d{1,3}){3}$");
    private static final Pattern IPV6 = Pattern.compile("^[0-9a-fA-F:.]*:[0-9a-fA-F:.]*$");

    private record Range(byte[] network, int bits) {
    }

    private final List<Range> ranges;

    private IpRanges(List<Range> ranges) {
        this.ranges = ranges;
    }

    public static IpRanges parse(Collection<String> cidrs) {
        return new IpRanges(cidrs.stream().map(String::trim).filter(s -> !s.isEmpty()).map(IpRanges::range).toList());
    }

    public static boolean isIpLiteral(String s) {
        return s != null && (IPV4.matcher(s).matches() || IPV6.matcher(s).matches());
    }

    public boolean contains(String ip) {
        byte[] addr = bytes(ip);
        if (addr == null) {
            return false;
        }
        for (Range r : ranges) {
            if (r.network().length == addr.length && prefix(addr, r.bits()).equals(prefix(r.network(), r.bits()))) {
                return true;
            }
        }
        return false;
    }

    private static Range range(String cidr) {
        String[] parts = cidr.split("/");
        byte[] net = bytes(parts[0]);
        if (net == null) {
            throw new IllegalArgumentException("CIDR không hợp lệ: " + cidr);
        }
        return new Range(net, parts.length > 1 ? Integer.parseInt(parts[1]) : net.length * 8);
    }

    private static byte[] bytes(String ip) {
        if (!isIpLiteral(ip)) {
            return null;
        }
        try {
            return InetAddress.getByName(ip).getAddress();
        } catch (UnknownHostException e) {
            return null;
        }
    }

    private static BigInteger prefix(byte[] addr, int bits) {
        return new BigInteger(1, addr).shiftRight(addr.length * 8 - bits);
    }
}
