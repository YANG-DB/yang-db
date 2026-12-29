package com.yangdb.fuse.dispatcher.cursor;

/*-
 * #%L
 * fuse-core
 * %%
 * Copyright (C) 2016 - 2026 The YangDb Graph Database Project
 * %%
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * #L%
 */

import com.codahale.metrics.MetricRegistry;
import com.yangdb.fuse.model.budget.BudgetBreach;
import com.yangdb.fuse.model.budget.BudgetExceededException;
import com.yangdb.fuse.model.budget.TraversalBudget;
import com.yangdb.fuse.model.resourceInfo.FuseError;
import org.junit.Test;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Proxy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

/**
 * KNOWN_ISSUES Q53: the logging cursor wrapped a cursor's failure in a {@code FuseErrorException} without its cause, so a
 * refused traversal budget reached the routes as a plain error and was answered 500 on a live engine. It now lets the
 * budget refusal go up as it is, and any other refusal (F18: a sum out of range); other failures are still wrapped.
 */
public class LoggingCursorBudgetTest {
    private static LoggingCursor failingWith(RuntimeException e) {
        Cursor cursor = (Cursor) Proxy.newProxyInstance(LoggingCursorBudgetTest.class.getClassLoader(), new Class[]{Cursor.class},
                (proxy, method, args) -> {
                    throw e;
                });
        return new LoggingCursor(cursor, LoggerFactory.getLogger(LoggingCursorBudgetTest.class), new MetricRegistry());
    }

    @Test
    public void testBudgetRefusalGoesUpUnwrapped() {
        BudgetExceededException refused = new BudgetExceededException(new BudgetBreach(TraversalBudget.MAX_NODES, 3, "A"));
        try {
            failingWith(refused).getNextResults(10);
            fail("the refusal is thrown");
        } catch (BudgetExceededException e) {
            assertSame(refused, e);
        }
    }

    @Test
    public void testBudgetRefusalWrappedByTheTraversalGoesUpUnwrapped() {
        BudgetExceededException refused = new BudgetExceededException(new BudgetBreach(TraversalBudget.MAX_NODES, 3, "A"));
        try {
            failingWith(new IllegalStateException("traversal failed", refused)).getNextResults(10);
            fail("the refusal is thrown");
        } catch (BudgetExceededException e) {
            assertSame(refused, e);
        }
    }

    @Test
    public void testAnyOtherRefusalGoesUpUnwrappedToKeepItsStatus() {
        for (FuseError error : new FuseError[]{new FuseError.Unprocessable("code", "text"), new FuseError.Refusal("code", "text")}) {
            FuseError.FuseErrorException refused = new FuseError.FuseErrorException("text", error);
            try {
                failingWith(refused).getNextResults(10);
                fail("the refusal is thrown");
            } catch (FuseError.FuseErrorException e) {
                assertSame(refused, e);
            }
        }
    }

    @Test
    public void testOtherFailureIsStillACursorError() {
        IllegalStateException boom = new IllegalStateException("boom");
        try {
            failingWith(boom).getNextResults(10);
            fail("the failure is thrown");
        } catch (FuseError.FuseErrorException e) {
            assertSame("Q87: the page driver looks for a missing index in the cause", boom, e.getCause());
            assertEquals("Cursor Error", e.getError().getErrorCode());
            assertEquals("boom", e.getError().getErrorDescription());
        }
    }

    @Test
    public void testInFindsTheRefusalInTheCausesOrNothing() {
        BudgetExceededException refused = new BudgetExceededException(new BudgetBreach(TraversalBudget.MAX_NODES, 3, "A"));
        assertSame(refused, BudgetExceededException.in(new RuntimeException(new RuntimeException(refused))));
        assertNull(BudgetExceededException.in(new RuntimeException("boom")));
        assertNull(BudgetExceededException.in(null));
    }
}
