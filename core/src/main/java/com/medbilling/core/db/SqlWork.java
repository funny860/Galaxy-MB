package com.medbilling.core.db;

import java.sql.Connection;
import java.sql.SQLException;

/** A piece of database work run on the shop database's connection. */
@FunctionalInterface
public interface SqlWork<T> {
    T run(Connection c) throws SQLException;
}
