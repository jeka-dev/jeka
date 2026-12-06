package dev.jeka.core.api.system;

import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.*;

// JkLog calls 'handle' by reflection when the decorator comes from another class loader
class JkLogHandleMethodTest {

    @Test
    void handleMethod_isFoundOnDecoratorsAndMissingElsewhere() throws Exception {
        Method handleMethod = JkLog.class.getDeclaredMethod("handleMethod", Class.class, Class.class);
        handleMethod.setAccessible(true);

        Method found = (Method) handleMethod.invoke(null, JkFlatLogDecorator.class, JkLog.JkLogEvent.class);
        assertEquals("handle", found.getName());

        InvocationTargetException e = assertThrows(InvocationTargetException.class,
                () -> handleMethod.invoke(null, Object.class, JkLog.JkLogEvent.class));
        assertInstanceOf(NoSuchMethodException.class, e.getCause());
    }
}
