package com.yangdb.fuse.services.appRegistrars;

import com.yangdb.fuse.dispatcher.resource.store.ResourceStore;
import org.junit.Assert;
import org.junit.Test;

import java.lang.reflect.Proxy;

/**
 * F35.2: the clean-up of saved results ({@code DELETE /fuse/projection?olderThan=}) also deletes the expired saved
 * pages, and a failure there doesn't fail the clean-up.
 */
public class ExpirePagesTest {

    private static ResourceStore store(java.util.function.LongUnaryOperator deleteExpiredPages) {
        return (ResourceStore) Proxy.newProxyInstance(ResourceStore.class.getClassLoader(), new Class[]{ResourceStore.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("deleteExpiredPages"))
                        return deleteExpiredPages.applyAsLong((Long) args[0]);
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    @Test
    public void testExpiredPagesAreDeletedAsOfNow() {
        long before = System.currentTimeMillis();
        long[] asOf = {0};
        Assert.assertEquals(3, QueryControllerRegistrar.API.expirePages(store(now -> {
            asOf[0] = now;
            return 3;
        })));
        Assert.assertTrue(asOf[0] >= before && asOf[0] <= System.currentTimeMillis());
    }

    @Test
    public void testFailureToDeletePagesIsNotAnError() {
        Assert.assertEquals(0, QueryControllerRegistrar.API.expirePages(store(now -> {
            throw new IllegalStateException("system index unavailable");
        })));
    }
}
