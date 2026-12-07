package dev.jeka.core.tool;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class KBeanActionCompareTest {

    static class BeanA extends KBean {
    }

    static class BeanB extends KBean {
    }

    @Test
    void compareTo_sameBean_initFirstThenSettingsThenInvokes() {
        KBeanAction invoke = KBeanAction.ofInvoke(BeanA.class, "run");
        KBeanAction set = KBeanAction.ofSetValue(BeanA.class, "field", "v", "test");
        KBeanAction init = KBeanAction.ofInitialization(BeanA.class);
        List<KBeanAction> actions = new ArrayList<>(List.of(invoke, set, init));
        actions.sort(invoke.compareTo());
        assertEquals(List.of(init, set, invoke), actions);
    }

    @Test
    void compareTo_differentBeans_keepOrder() {
        KBeanAction invokeA = KBeanAction.ofInvoke(BeanA.class, "run");
        KBeanAction initB = KBeanAction.ofInitialization(BeanB.class);
        assertEquals(0, invokeA.compareTo().compare(invokeA, initB));
    }

}
