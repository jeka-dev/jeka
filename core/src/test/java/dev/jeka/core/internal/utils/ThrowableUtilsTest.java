package dev.jeka.core.internal.utils;

import org.junit.jupiter.api.Test;

class ThrowableUtilsTest {

    @Test
    public void printStackTrace() {
        Exception e = nestedException();
        e.printStackTrace();
        System.out.println("---------------");
        ThrowableUtils.printStackTrace(System.err, e, 2);
    }

    private Exception stackedException(int stackCount, Exception cause) {
        if (stackCount == 0) {
            return new IllegalArgumentException("My message", cause);
        }
        return stackedException(stackCount -1, cause);
    }

    private Exception nestedException() {
        return stackedException(10, stackedException(8, null));
    }
}