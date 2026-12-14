/*
 * Copyright 2014-2024  the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *       https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 *  limitations under the License.
 */

package dev.jeka.core.api.testing.embedded.junitplatform;

import dev.jeka.core.api.function.JkUnaryOperator;
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.api.testing.JkInternalJunitDoer;
import dev.jeka.core.api.testing.JkTestProcessor;
import dev.jeka.core.api.testing.JkTestResult;
import dev.jeka.core.api.testing.JkTestSelection;
import dev.jeka.core.api.utils.JkUtilsIO;
import dev.jeka.core.api.utils.JkUtilsString;
import dev.jeka.core.api.file.JkPathTree;
import dev.jeka.core.api.utils.JkUtilsPath;
import org.junit.platform.engine.DiscoverySelector;
import org.junit.platform.engine.Filter;
import org.junit.platform.engine.FilterResult;
import org.junit.platform.engine.UniqueId;
import org.junit.platform.engine.support.descriptor.ClassSource;
import org.junit.platform.engine.TestSource;
import org.junit.platform.engine.TestTag;
import org.junit.platform.engine.discovery.ClassNameFilter;
import org.junit.platform.engine.discovery.DiscoverySelectors;
import org.junit.platform.engine.support.descriptor.MethodSource;
import org.junit.platform.launcher.*;
import org.junit.platform.launcher.core.LauncherConfig;
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder;
import org.junit.platform.launcher.core.LauncherFactory;
import org.junit.platform.launcher.listeners.SummaryGeneratingListener;
import org.junit.platform.launcher.listeners.TestExecutionSummary;
import org.junit.platform.reporting.legacy.xml.LegacyXmlReportGeneratingListener;

import java.io.PrintWriter;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * Runs tests with the JUnit Platform launcher. Loaded in a dedicated class loader holding the JUnit libraries.
 */
class JunitPlatformDoer implements JkInternalJunitDoer {

    static JunitPlatformDoer of() {
        return new JunitPlatformDoer();
    }

    public JkTestResult launch(JkTestProcessor.JkEngineBehavior engineBehavior, JkTestSelection testSelection) {
        Launcher launcher = createLauncher(engineBehavior);
        TestPlan testPlan = launcher.discover(discoveryRequestBuilder(testSelection).build());

        // Setting forced listeners
        SummaryGeneratingListener summaryListener = new SummaryGeneratingListener();
        List<TestExecutionListener> listeners = new LinkedList<>();
        listeners.add(summaryListener);
        JkTestProcessor.JkProgressStyle progressStyle = engineBehavior.getProgressStyle();
        if (progressStyle != null) {
            TestExecutionListener progressListener = ProgressListeners.get(progressStyle);
            listeners.add(progressListener);
        }
        Path legacyReportRir = engineBehavior.getLegacyReportDir();
        if (legacyReportRir!= null) {
            LegacyXmlReportGeneratingListener reportGeneratingListener = new LegacyXmlReportGeneratingListener(
                    legacyReportRir, new PrintWriter(JkUtilsIO.nopOutputStream()));
            listeners.add(reportGeneratingListener);
        }
        listeners.add(new RestoreJkLogListener());

        // Execution
        launcher.execute(testPlan, listeners.toArray(new TestExecutionListener[0]));
        TestExecutionSummary summary = summaryListener.getSummary();
        return toTestResult(summary);
    }

    @Override
    public JkTestResult launchDispatched(JkTestProcessor.JkEngineBehavior engineBehavior,
                                         JkTestSelection testSelection,
                                         JkInternalJunitDoer.UnitDispatcher dispatcher) {
        Launcher launcher = createLauncher(engineBehavior);
        TestPlan testPlan = launcher.discover(discoveryRequestBuilder(testSelection).build());

        // Units are the children of the engines, typically top-level test classes. All JVMs discover the same
        // ones: they are sorted so that they register the same list.
        Map<String, TestIdentifier> units = new TreeMap<>();
        for (TestIdentifier root : testPlan.getRoots()) {
            for (TestIdentifier child : testPlan.getChildren(root)) {
                units.put(child.getUniqueId(), child);
            }
        }
        List<String> labels = units.values().stream().map(JunitPlatformDoer::unitLabel).collect(Collectors.toList());
        dispatcher.registerUnits(new ArrayList<>(units.keySet()), labels);

        Path reportDir = engineBehavior.getLegacyReportDir();
        Path unitReportDir = reportDir == null ? null : JkUtilsPath.createTempDirectory("jeka-test-report-");
        JkTestResult result = JkTestResult.of();
        try {
            for (String id = dispatcher.next(); id != null; id = dispatcher.next()) {
                TestIdentifier unit = units.get(id);
                if (unit == null) {  // Not discovered by this JVM: should not happen
                    JkLog.warn("Test unit %s not found in this JVM: skipped.", id);
                    continue;
                }
                dispatcher.unitStarted(id);
                long start = System.nanoTime();
                JkTestResult unitResult = executeUnit(launcher, engineBehavior, testSelection, unit, unitReportDir);
                if (reportDir != null) {
                    moveUnitReport(unit, unitReportDir, reportDir);
                }
                result = result.and(unitResult);
                dispatcher.unitFinished(id, (System.nanoTime() - start) / 1_000_000, unitResult);
            }
        } finally {
            if (unitReportDir != null) {
                JkPathTree.of(unitReportDir).deleteRootIfExist();
            }
        }
        return result;
    }

    private JkTestResult executeUnit(Launcher launcher, JkTestProcessor.JkEngineBehavior engineBehavior,
                                     JkTestSelection testSelection, TestIdentifier unit, Path unitReportDir) {
        UniqueId unitId = UniqueId.parse(unit.getUniqueId());
        TestSource source = unit.getSource().orElse(null);
        DiscoverySelector selector = source instanceof ClassSource
                ? DiscoverySelectors.selectClass(((ClassSource) source).getClassName())
                : DiscoverySelectors.selectUniqueId(unitId);
        LauncherDiscoveryRequestBuilder requestBuilder = LauncherDiscoveryRequestBuilder.request()
                .filters(getFilters(testSelection))
                .selectors(selector);
        if (testSelection.getDiscoveryConfigurer() != null) {
            requestBuilder = testSelection.getDiscoveryConfigurer().apply(requestBuilder);
        }

        // Keeps only the unit, its ancestors and descendants, even if the discovery configurer adds selectors
        PostDiscoveryFilter unitFilter = descriptor -> {
            UniqueId id = descriptor.getUniqueId();
            return FilterResult.includedIf(id.hasPrefix(unitId) || unitId.hasPrefix(id));
        };
        requestBuilder.filters(unitFilter);

        SummaryGeneratingListener summaryListener = new SummaryGeneratingListener();
        List<TestExecutionListener> listeners = new LinkedList<>();
        listeners.add(summaryListener);
        TestExecutionListener progressListener = ProgressListeners.getForUnit(engineBehavior.getProgressStyle());
        if (progressListener != null) {
            listeners.add(progressListener);
        }
        if (unitReportDir != null) {
            listeners.add(new LegacyXmlReportGeneratingListener(unitReportDir,
                    new PrintWriter(JkUtilsIO.nopOutputStream())));
        }
        listeners.add(new RestoreJkLogListener());
        launcher.execute(requestBuilder.build(), listeners.toArray(new TestExecutionListener[0]));
        return toTestResult(summaryListener.getSummary());
    }

    // The legacy report is a file per engine, named after it: reports of units are renamed after the unit so that
    // they don't overwrite each other.
    private static void moveUnitReport(TestIdentifier unit, Path unitReportDir, Path reportDir) {
        String engine = UniqueId.parse(unit.getUniqueId()).getSegments().get(0).getValue();
        String fileName = "TEST-" + unitLabel(unit).replaceAll("[^A-Za-z0-9._$-]", "_") + ".xml";
        for (Path file : JkUtilsPath.listDirectChildren(unitReportDir)) {
            if (file.getFileName().toString().equals("TEST-" + engine + ".xml")) {
                JkUtilsPath.createDirectories(reportDir);
                JkUtilsPath.move(file, reportDir.resolve(fileName), StandardCopyOption.REPLACE_EXISTING);
            } else {
                JkUtilsPath.deleteIfExists(file);
            }
        }
    }

    private static String unitLabel(TestIdentifier unit) {
        TestSource source = unit.getSource().orElse(null);
        if (source instanceof ClassSource) {
            return ((ClassSource) source).getClassName();
        }
        return unit.getDisplayName();
    }

    private static Launcher createLauncher(JkTestProcessor.JkEngineBehavior engineBehavior) {
        LauncherConfig.Builder launcherBuilder = LauncherConfig.builder();
        JkUnaryOperator<LauncherConfig.Builder> launcherEnhancer = engineBehavior.getLauncherConfigurer();
        launcherBuilder = launcherEnhancer == null ? launcherBuilder : launcherEnhancer.apply(launcherBuilder);
        return LauncherFactory.create(launcherBuilder.build());
    }

    private static LauncherDiscoveryRequestBuilder discoveryRequestBuilder(JkTestSelection testSelection) {
        LauncherDiscoveryRequestBuilder requestBuilder = LauncherDiscoveryRequestBuilder.request()
                .filters(getFilters(testSelection));
        if (testSelection.getUniqueIds().isEmpty()) {
            requestBuilder.selectors(
                    DiscoverySelectors.selectClasspathRoots(testSelection.getTestClassRoots().toSet()));
        } else {  // Retry of failed tests
            requestBuilder.selectors(testSelection.getUniqueIds().stream()
                    .map(DiscoverySelectors::selectUniqueId)
                    .collect(Collectors.toList()));
        }
        if (testSelection.getDiscoveryConfigurer() != null) {
            requestBuilder = testSelection.getDiscoveryConfigurer().apply(requestBuilder);
        }
        return requestBuilder;
    }

    /**
     * Anonymous classes (<code>Outer$1</code>) and the classes nested in them. A test framework cannot run them, but an
     * anonymous subclass of a test class inherits its test methods: without this filter, JUnit Jupiter reports it at
     * discovery ("must not be anonymous. It will not be executed").
     */
    static final String ANONYMOUS_CLASS_PATTERN = ".*\\$[0-9]+(\\$.*)?";

    private static Filter[] getFilters(JkTestSelection testSelection) {
        List<Filter> result = new LinkedList<>();
        result.add(new EnclosedNestedClassFilter());
        result.add(ClassNameFilter.excludeClassNamePatterns(ANONYMOUS_CLASS_PATTERN));
        if (!testSelection.getIncludePatterns().isEmpty()) {
            result.add(ClassNameFilter.includeClassNamePatterns(toArray(testSelection.getIncludePatterns())));
        }
        if (!testSelection.getExcludePatterns().isEmpty()) {
            result.add(ClassNameFilter.excludeClassNamePatterns(toArray(testSelection.getExcludePatterns())));
        }
        if (!testSelection.getIncludeTags().isEmpty()) {
            result.add(TagFilter.includeTags(toArray(testSelection.getIncludeTags())));
        }
        if (!testSelection.getExcludeTags().isEmpty()) {
            result.add(TagFilter.excludeTags(toArray(testSelection.getExcludeTags())));
        }
        return result.toArray(new Filter[0]);
    }

    private static JkTestResult toTestResult(TestExecutionSummary summary) {
        JkTestResult.JkCount containerCount = JkTestResult.JkCount.of(
                summary.getContainersFoundCount(),
                summary.getContainersStartedCount(),
                summary.getContainersSkippedCount(),
                summary.getContainersAbortedCount(),
                summary.getContainersSucceededCount(),
                summary.getContainersFailedCount());
        JkTestResult.JkCount testCount = JkTestResult.JkCount.of(
                summary.getTestsFoundCount(),
                summary.getTestsStartedCount(),
                summary.getTestsSkippedCount(),
                summary.getTestsAbortedCount(),
                summary.getTestsSucceededCount(),
                summary.getTestsFailedCount());
        List<JkTestResult.JkFailure> failures = summary.getFailures().stream()
                .map(JunitPlatformDoer::toFailure)
                .collect(Collectors.toList());
        return JkTestResult.of(summary.getTimeStarted(), summary.getTimeFinished(),
                containerCount, testCount, failures);
    }

    private static String[] toArray(Set<String> strings) {
        return new ArrayList<>(strings).toArray(new String[0]);
    }

    private static JkTestResult.JkFailure toFailure(TestExecutionSummary.Failure failure) {
        JkTestResult.JkTestIdentifier.JkType type;
        switch (failure.getTestIdentifier().getType()) {
            case CONTAINER:
                type = JkTestResult.JkTestIdentifier.JkType.CONTAINER;
                break;
            case CONTAINER_AND_TEST:
                type = JkTestResult.JkTestIdentifier.JkType.CONTAINER_AND_TEST;
                break;
            default:
                type = JkTestResult.JkTestIdentifier.JkType.TEST;
                break;
        }
        TestIdentifier testIdentifier = failure.getTestIdentifier();
        String testId = testIdentifier.getUniqueId();
        String displayName = presentableName(testIdentifier);
        Set<String> tags = failure.getTestIdentifier().getTags().stream().map(TestTag::toString)
                .collect(Collectors.toSet());
        JkTestResult.JkTestIdentifier id = JkTestResult.JkTestIdentifier.of(type, testId,
                displayName, tags);
        return JkTestResult.JkFailure.of(id,
                failure.getException().getClass().getName(),
                failure.getException().getMessage(),
                failure.getException().getStackTrace());
    }

    private static String presentableName(TestIdentifier testIdentifier) {
        TestSource testSource = testIdentifier.getSource().orElse(null);
        if (testSource == null) {
            return testIdentifier.getLegacyReportingName();
        }
        if (testSource instanceof MethodSource) {
            String classname = ((MethodSource) testSource).getClassName();
            return JkUtilsString.removePackagePrefix(classname) + "." + testIdentifier.getLegacyReportingName();
        }
        return testIdentifier.getLegacyReportingName();
    }

    private static class RestoreJkLogListener implements TestExecutionListener {

        @Override
        public void testPlanExecutionStarted(TestPlan testPlan) {
            JkLog.JkState.save();
        }

        @Override
        public void testPlanExecutionFinished(TestPlan testPlan) {
            JkLog.JkState.restore();
        }
    }

}
