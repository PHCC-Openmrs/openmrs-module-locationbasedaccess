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

import java.io.Serializable;

import org.apache.commons.lang3.ObjectUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.hibernate.EmptyInterceptor;
import org.hibernate.type.Type;
import org.openmrs.TestOrder;
import org.openmrs.User;
import org.openmrs.api.APIAuthenticationException;
import org.openmrs.api.APIException;
import org.openmrs.api.context.Context;
import org.openmrs.api.context.Daemon;
import org.openmrs.module.locationbasedaccess.LocationBasedAccessConstants;

/**
 * Only lets a lab order be worked on from a session logged in at the location it was ordered at.
 * <p>
 * Every step a lab takes on an order -- picking it up, rejecting it, entering or approving its results --
 * is a change to the order's fulfiller status (REST {@code POST order/{uuid}/fulfillerdetails}), so that
 * change is what is refused when the session's location is not the location of the order's encounter.
 * Like {@link VisitEndLocationInterceptor} it is checked at flush time, so it holds however the change
 * gets written.
 * <p>
 * Exempt: daemon threads, super users and holders of
 * {@link LocationBasedAccessConstants#FULFILL_LAB_ORDERS_AT_ANY_LOCATION_PRIVILEGE}, orders whose encounter
 * has no location, and everything when
 * {@link LocationBasedAccessConstants#LAB_ORDER_FULFILLMENT_RESTRICTION_GLOBAL_PROPERTY_NAME} is "false".
 * Other order types (e.g. drug orders) are not affected.
 */
public class LabOrderLocationInterceptor extends EmptyInterceptor {

    private static final long serialVersionUID = 1L;

    private static final Log log = LogFactory.getLog(LabOrderLocationInterceptor.class);

    @Override
    public boolean onFlushDirty(Object entity, Serializable id, Object[] currentState, Object[] previousState,
                                String[] propertyNames, Type[] types) {
        // previousState is null only for a detached order being re-attached; its old status is unknown.
        if (!(entity instanceof TestOrder) || previousState == null || id == null) {
            return false;
        }
        int statusIndex = indexOf(propertyNames, "fulfillerStatus");
        if (statusIndex < 0 || ObjectUtils.equals(previousState[statusIndex], currentState[statusIndex])) {
            return false;
        }
        checkMayFulfillOrder(id);
        return false;
    }

    void checkMayFulfillOrder(Serializable orderId) {
        if (Daemon.isDaemonThread()) {
            return;
        }
        User user;
        Integer sessionLocationId;
        try {
            user = Context.getAuthenticatedUser();
            sessionLocationId = Context.getUserContext().getLocationId();
        } catch (APIException noUserContext) {
            // No user context: system code outside a request, not someone working on an order.
            return;
        }
        if (user == null || Daemon.isDaemonUser(user)
                || user.hasPrivilege(LocationBasedAccessConstants.FULFILL_LAB_ORDERS_AT_ANY_LOCATION_PRIVILEGE)) {
            return;
        }
        OrderLocation orderLocation = findOrderLocation(orderId);
        if (orderLocation == null || orderLocation.id == null || orderLocation.id.equals(sessionLocationId)
                || !isRestrictionEnabled()) {
            return;
        }
        throw new APIAuthenticationException(buildMessage(orderLocation.name));
    }

    static String buildMessage(String locationName) {
        if (StringUtils.isBlank(locationName)) {
            return "This lab order was placed at a different location. Log in at that location to work on it.";
        }
        return "This lab order was placed at " + locationName + ". Log in at " + locationName + " to work on it.";
    }

    /**
     * The location of the order's encounter, read from the database rather than through the order's
     * encounter, which may be a lazy proxy that must not be initialised mid-flush.
     */
    protected OrderLocation findOrderLocation(Serializable orderId) {
        Object[] row = FlushTimeQuery.firstRow("select e.location_id, l.name from orders o"
                + " join encounter e on e.encounter_id = o.encounter_id"
                + " left join location l on l.location_id = e.location_id where o.order_id = ?", 2, orderId);
        if (row == null || row[0] == null) {
            return null;
        }
        return new OrderLocation(((Number) row[0]).intValue(), row[1] == null ? null : row[1].toString());
    }

    protected boolean isRestrictionEnabled() {
        try {
            return FlushTimeQuery.isRestrictionEnabled(
                    LocationBasedAccessConstants.LAB_ORDER_FULFILLMENT_RESTRICTION_GLOBAL_PROPERTY_NAME);
        } catch (RuntimeException e) {
            log.warn("Could not read " + LocationBasedAccessConstants.LAB_ORDER_FULFILLMENT_RESTRICTION_GLOBAL_PROPERTY_NAME
                    + "; enforcing the lab order location rule", e);
            return true;
        }
    }

    private static int indexOf(String[] propertyNames, String name) {
        for (int i = 0; i < propertyNames.length; i++) {
            if (name.equals(propertyNames[i])) {
                return i;
            }
        }
        return -1;
    }

    static final class OrderLocation {

        final Integer id;

        final String name;

        OrderLocation(Integer id, String name) {
            this.id = id;
            this.name = name;
        }
    }
}
