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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.fail;

import java.io.Serializable;

import org.junit.After;
import org.junit.Test;
import org.openmrs.DrugOrder;
import org.openmrs.TestOrder;
import org.openmrs.User;
import org.openmrs.api.APIAuthenticationException;
import org.openmrs.api.context.Context;
import org.openmrs.api.context.UserContext;
import org.openmrs.module.locationbasedaccess.LocationBasedAccessConstants;

/**
 * Plain unit tests (no Spring context), like {@link VisitEndLocationInterceptorTest}: the order's location
 * lookup and the global property are stubbed instead of read from a database.
 */
public class LabOrderLocationInterceptorTest {

    private static final String[] PROPERTY_NAMES = { "patient", "encounter", "fulfillerStatus", "fulfillerComment" };

    private static final int SITE_A = 1;

    private static final int SITE_B = 2;

    // Order.FulfillerStatus only exists from core 2.2; the interceptor just compares the values.
    private static final Object NOT_PICKED = null;

    private static final Object IN_PROGRESS = "IN_PROGRESS";

    private static final Object COMPLETED = "COMPLETED";

    private boolean restrictionEnabled = true;

    private LabOrderLocationInterceptor.OrderLocation orderLocation = new LabOrderLocationInterceptor.OrderLocation(
            SITE_A, "Deir Al-Balah PHCC");

    private final LabOrderLocationInterceptor interceptor = new LabOrderLocationInterceptor() {
        @Override
        protected OrderLocation findOrderLocation(Serializable orderId) {
            return orderLocation;
        }

        @Override
        protected boolean isRestrictionEnabled() {
            return restrictionEnabled;
        }
    };

    @After
    public void clearUserContext() {
        Context.clearUserContext();
    }

    @Test
    public void pickingUpALabOrderFromAnotherLocation_isRefused() {
        loginAt(SITE_B, user(false));
        try {
            flushStatusChange(new TestOrder(), NOT_PICKED, IN_PROGRESS);
            fail("expected the pick-up to be refused");
        }
        catch (APIAuthenticationException expected) {
            assertEquals("This lab order was placed at Deir Al-Balah PHCC. Log in at Deir Al-Balah PHCC to work on it.",
                    expected.getMessage());
        }
    }

    @Test(expected = APIAuthenticationException.class)
    public void completingALabOrderFromAnotherLocation_isRefused() {
        loginAt(SITE_B, user(false));
        flushStatusChange(new TestOrder(), IN_PROGRESS, COMPLETED);
    }

    @Test(expected = APIAuthenticationException.class)
    public void workingOnALabOrderWithNoSessionLocation_isRefused() {
        loginAt(null, user(false));
        flushStatusChange(new TestOrder(), NOT_PICKED, IN_PROGRESS);
    }

    @Test
    public void pickingUpALabOrderAtItsOwnLocation_isAllowed() {
        loginAt(SITE_A, user(false));
        assertFalse(flushStatusChange(new TestOrder(), NOT_PICKED, IN_PROGRESS));
    }

    @Test
    public void holderOfTheAnyLocationPrivilege_mayWorkOnOrdersElsewhere() {
        loginAt(SITE_B, user(true));
        flushStatusChange(new TestOrder(), NOT_PICKED, IN_PROGRESS);
    }

    @Test
    public void globalPropertyFalse_turnsTheRuleOff() {
        restrictionEnabled = false;
        loginAt(SITE_B, user(false));
        flushStatusChange(new TestOrder(), NOT_PICKED, IN_PROGRESS);
    }

    @Test
    public void orderWithoutALocation_isNotRestricted() {
        orderLocation = null;
        loginAt(SITE_B, user(false));
        flushStatusChange(new TestOrder(), NOT_PICKED, IN_PROGRESS);
    }

    @Test
    public void changesThatLeaveTheStatusAlone_areNotChecked() {
        loginAt(SITE_B, user(false));
        flushStatusChange(new TestOrder(), IN_PROGRESS, IN_PROGRESS);
    }

    @Test
    public void drugOrders_areNotRestricted() {
        loginAt(SITE_B, user(false));
        flushStatusChange(new DrugOrder(), NOT_PICKED, IN_PROGRESS);
    }

    @Test
    public void unnamedLocation_getsAGenericMessage() {
        assertEquals("This lab order was placed at a different location. Log in at that location to work on it.",
                LabOrderLocationInterceptor.buildMessage(null));
    }

    private boolean flushStatusChange(Object order, Object from, Object to) {
        Object[] previous = { null, null, from, null };
        Object[] current = { null, null, to, null };
        return interceptor.onFlushDirty(order, 7, current, previous, PROPERTY_NAMES, null);
    }

    private static User user(final boolean mayFulfillAnywhere) {
        User user = new User() {
            @Override
            public boolean hasPrivilege(String privilege) {
                return mayFulfillAnywhere
                        && LocationBasedAccessConstants.FULFILL_LAB_ORDERS_AT_ANY_LOCATION_PRIVILEGE.equals(privilege);
            }
        };
        user.setUuid("test-user-uuid");
        return user;
    }

    private static void loginAt(final Integer locationId, final User user) {
        Context.setUserContext(new UserContext() {
            @Override
            public User getAuthenticatedUser() {
                return user;
            }

            @Override
            public Integer getLocationId() {
                return locationId;
            }
        });
    }
}
