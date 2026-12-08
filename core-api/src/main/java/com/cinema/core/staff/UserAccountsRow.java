package com.cinema.core.staff;

import com.cinema.core.auth.UserAccounts;
import java.sql.ResultSet;
import java.sql.SQLException;

final class UserAccountsRow {

    private UserAccountsRow() {
    }

    static UserAccounts.UserRow of(ResultSet rs) throws SQLException {
        return UserAccounts.map(rs, 0);
    }
}
