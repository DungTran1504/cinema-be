package com.cinema.testsupport;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;

/** Giữ hết kết nối của một pool tới lúc close(), để lời gọi mới phải chờ. */
public final class BusyPool implements AutoCloseable {

    private final List<Connection> held = new ArrayList<>();

    public BusyPool(DataSource dataSource, int size) throws SQLException {
        for (int i = 0; i < size; i++) {
            held.add(dataSource.getConnection());
        }
    }

    @Override
    public void close() throws SQLException {
        for (Connection c : held) {
            c.close();
        }
        held.clear();
    }
}
