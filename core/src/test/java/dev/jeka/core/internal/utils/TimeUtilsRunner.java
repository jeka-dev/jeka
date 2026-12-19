package dev.jeka.core.internal.utils;

class TimeUtilsRunner {

    public static void main(String[] args) {
        final String pattern = "yyyyMMdd.HHmmss";
        System.out.println(TimeUtils.now(pattern));
        System.out.println(TimeUtils.nowUtc(pattern));
    }

}
