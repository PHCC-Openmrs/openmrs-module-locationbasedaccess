/**
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 * <p>
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.locationbasedaccess.aop.interceptor;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.hibernate.SessionFactory;
import org.hibernate.jdbc.Work;
import org.openmrs.api.context.Context;

/**
 * Reads for the module's Hibernate interceptors. They run in the middle of a flush, where going through
 * OpenMRS services (or initialising a lazy proxy) could start another flush, so they query over plain JDBC
 * on the current session's connection instead; that sees this transaction's own uncommitted rows too.
 */
final class FlushTimeQuery {

    private FlushTimeQuery() {
    }

    /**
     * @return the first row of the query's result, its first {@code columns} columns as returned by JDBC,
     *         or null when there is no row
     */
    static Object[] firstRow(final String sql, final int columns, final Object... parameters) {
        List<SessionFactory> factories = Context.getRegisteredComponents(SessionFactory.class);
        final Object[][] row = new Object[1][];
        factories.get(0).getCurrentSession().doWork(new Work() {
            @Override
            public void execute(Connection connection) throws SQLException {
                PreparedStatement statement = connection.prepareStatement(sql);
                try {
                    for (int i = 0; i < parameters.length; i++) {
                        statement.setObject(i + 1, parameters[i]);
                    }
                    ResultSet resultSet = statement.executeQuery();
                    if (resultSet.next()) {
                        row[0] = new Object[columns];
                        for (int i = 0; i < columns; i++) {
                            row[0][i] = resultSet.getObject(i + 1);
                        }
                    }
                    resultSet.close();
                } finally {
                    statement.close();
                }
            }
        });
        return row[0];
    }

    /** @return whether a restriction's global property leaves it on: anything but "false" does. */
    static boolean isRestrictionEnabled(String globalPropertyName) {
        Object[] row = firstRow("select property_value from global_property where property = ?", 1, globalPropertyName);
        String value = row == null || row[0] == null ? null : row[0].toString();
        return !"false".equalsIgnoreCase(StringUtils.trim(value));
    }
}
