package com.hwservice.copilot.analytics;

import com.hwservice.copilot.analytics.ReadOnlySqlExecutor.QueryResult;

/** Runs one SQL statement that the guard already accepted. */
public interface QueryExecutor {
    QueryResult run(String sql);
}
