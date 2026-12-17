package org.lflang.analyses.maude;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.google.inject.Injector;
import com.google.inject.Provider;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.resource.Resource;
import org.eclipse.emf.ecore.resource.ResourceSet;
import org.eclipse.lsp4j.DiagnosticSeverity;
import org.eclipse.xtext.generator.JavaIoFileSystemAccess;
import org.eclipse.xtext.util.CancelIndicator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lflang.AttributeUtils;
import org.lflang.DefaultMessageReporter;
import org.lflang.FileConfig;
import org.lflang.LFRuntimeModule;
import org.lflang.LFStandaloneSetup;
import org.lflang.ast.ASTUtils;
import org.lflang.generator.GeneratorArguments;
import org.lflang.generator.GeneratorBase;
import org.lflang.generator.LFGeneratorContext;
import org.lflang.generator.MainContext;
import org.lflang.generator.TargetTypes;
import org.lflang.generator.c.CTypes;
import org.lflang.generator.docker.DockerGenerator;
import org.lflang.lf.Attribute;
import org.lflang.lf.Reactor;
import org.lflang.target.Target;
import org.lflang.target.property.VerifyProperty;

class MaudeRegressionTest {

  private static final Path SOURCE_DIR = Path.of("test", "Maude", "src");
  private static final Path EXPECTED_DIR = Path.of("test", "Maude", "expected");

  private final Injector injector =
      new LFStandaloneSetup(new LFRuntimeModule()).createInjectorAndDoEMFRegistration();
  private final Provider<ResourceSet> resourceSetProvider = injector.getProvider(ResourceSet.class);
  private final JavaIoFileSystemAccess fileAccess =
      injector.getInstance(JavaIoFileSystemAccess.class);

  @TempDir Path tempDir;

  @Test
  void generatedModelsMatchGoldenFiles() throws IOException {
    var sources = filesWithExtension(SOURCE_DIR, ".lf");
    var expected = filesWithExtension(EXPECTED_DIR, ".maude");

    assertEquals(
        sources.stream().map(MaudeRegressionTest::stem).toList(),
        expected.stream().map(MaudeRegressionTest::stem).toList(),
        "Each LF regression fixture must have exactly one Maude golden file");

    for (Path source : sources) {
      Path generated = generateModel(source);
      Path golden = EXPECTED_DIR.resolve(stem(source) + ".maude");
      assertEquals(
          normalize(Files.readString(golden)),
          normalize(Files.readString(generated)),
          () -> "Generated Maude model differs from " + golden);
    }
  }

  @Test
  void twoTimelineModelMatchesGoldenFile() throws IOException {
    Path source = Path.of("test/Maude/generation-only/src/TwoTimelines.lf");
    Path golden = Path.of("test/Maude/generation-only/expected/TwoTimelines.maude");
    assertEquals(
        normalize(Files.readString(golden)), normalize(Files.readString(generateModel(source))));
  }

  @Test
  void maudeExecutionIsSkippedWhenVerifyPropertyIsFalse() throws IOException {
    Path source = SOURCE_DIR.resolve("MainReactorComponents.lf");

    var result = runVerificationHook(source, "verification-disabled", false);
    assertTrue(Files.isRegularFile(result.generatedModel()));
    assertFalse(
        result.context().getErrorReporter().getErrorsOccurred(),
        "Generating a Maude model without verification should not require Maude");
  }

  @Test
  void selectsSemanticsPerAnalysisAndOmitsUnusedModules() throws IOException {
    Path source = Files.createDirectories(tempDir.resolve("src")).resolve("Semantics.lf");
    Files.writeString(
        source,
        """
        target C
        @maude(analysis = "simulation", rewrites = 10)
        @maude(analysis = "simulation", semantics = "smallstep", rewrites = 10)
        @maude(analysis = "reachability", semantics = "logicaltime", timeBound = 1 nsec,
               goal = "count in Semantics == 1 /\\ ~(count in Semantics == 0)")
        @maude(analysis = "ltl", semantics = "smallstep", timeBound = 2 nsec,
               goal = "<> (count in Semantics == 1)")
        @maude(analysis = "reachability", semantics = "logicaltime", timeBound = 3 nsec,
               goal = "count in Semantics == 1")
        main reactor Semantics {
          state count: int = 0
          reaction(startup) {= self->count = 1; =}
        }
        """);
    String generated = Files.readString(generateModel(source));
    assertTrue(generated.contains("including ANALYZE-SIMULATION-LOGICALTIME ."));
    assertTrue(generated.contains("including ANALYZE-SIMULATION-SMALLSTEP ."));
    assertTrue(generated.contains("including ANALYZE-TIMEBOUNDED-SMALLSTEP ."));
    assertTrue(generated.contains("eq timeBound = 2 ."));
    assertTrue(
        generated.contains(
            """
            omod ANALYSIS-SEMANTICS-3 is
                including TEST-SEMANTICS .
                including ANALYZE-TIMEBOUNDED-LOGICALTIME .
                eq timeBound = 1 .
            endom
            """));
    assertTrue(
        generated.contains(
            """
            omod ANALYSIS-SEMANTICS-5 is
                including TEST-SEMANTICS .
                including ANALYZE-TIMEBOUNDED-LOGICALTIME .
                eq timeBound = 3 .
            endom
            """));
    assertTrue(generated.contains("search [1] in ANALYSIS-SEMANTICS-3 : initSystem in time 0"));
    assertTrue(generated.contains("search [1] in ANALYSIS-SEMANTICS-5 : initSystem in time 0"));
    assertTrue(
        generated.contains("red in MODELCHECKER-SEMANTICS-4 : modelCheck(initSystem in time 0"));
    assertFalse(generated.contains("including DYNAMICS-WITHOUT-TICK"));
    assertFalse(generated.contains("including LF-SEARCH-COMMAND"));
    assertFalse(generated.contains("including LF-OUTPUT-COUNTEREXAMPLE"));
    assertEquals(7, generated.lines().filter(line -> line.startsWith("omod ")).count());
  }

  @Test
  void generatesRewriteLimitedAndTimeBoundedSimulationsTogether() throws IOException {
    Path source = Files.createDirectories(tempDir.resolve("src")).resolve("SimulationLimits.lf");
    Files.writeString(
        source,
        """
        target C
        @maude(analysis = "simulation", rewrites = 10)
        @maude(analysis = "simulation", timeBound = 2 nsec, rewrites = 3)
        main reactor SimulationLimits {
          state count: int = 0
          reaction(startup) {= self->count = 1; =}
        }
        """);
    String generated = Files.readString(generateModel(source));
    assertEquals(
        2,
        generated
            .lines()
            .filter(line -> line.contains("including ANALYZE-SIMULATION-LOGICALTIME ."))
            .count());
    assertTrue(
        generated.contains("rew [10] in SIMULATION-SIMULATIONLIMITS-1 : initSystem in time 0 ."));
    assertTrue(
        generated.contains("rew [3] in SIMULATION-SIMULATIONLIMITS-2 : initSystem in time 0 ."));
    assertTrue(generated.contains("eq timeBound = 2 ."));
    assertFalse(generated.contains("including ANALYZE-TIMEBOUNDED"));
    assertFalse(generated.contains("timeBound INF"));
  }

  @Test
  void emitsPoliciesBasedOnWhetherMinimumSpacingIsDeclared() throws IOException {
    Path source = Files.createDirectories(tempDir.resolve("src")).resolve("ActionSpacing.lf");
    Files.writeString(
        source,
        """
        target C
        @maude(analysis = "simulation", rewrites = 1)
        main reactor ActionSpacing {
          logical action omitted: int
          logical action delayed(1 nsec): int
          logical action zero(0, 0): int
          logical action spaced(0, 2 nsec): int
          logical action dropping(0, 0, "drop"): int
          logical action replacing(0, 3 nsec, "replace"): int
          reaction(startup) {==}
        }
        """);
    String generated = Files.readString(generateModel(source));
    for (String name : List.of("omitted", "delayed")) {
      assertTrue(
          generated.contains(
              "ActionSpacing.m-la."
                  + name
                  + " : LogicalAction | minDelay : "
                  + (name.equals("delayed") ? 1 : 0)
                  + ", minSpacing : 0, policy : noMinSpacing"));
    }
    assertTrue(generated.contains("minSpacing : 0, policy : defer"));
    assertTrue(generated.contains("minSpacing : 2, policy : defer"));
    assertTrue(generated.contains("minSpacing : 0, policy : drop"));
    assertTrue(generated.contains("minSpacing : 3, policy : replace"));
    assertTrue(
        generated.contains(
            "startup : LogicalAction | minDelay : 0, minSpacing : 0, policy : noMinSpacing"));
  }

  @Test
  void emitsSharedModelTimingConfiguration() throws IOException {
    Path source = Files.createDirectories(tempDir.resolve("src")).resolve("ModelTiming.lf");
    String[] settings = {
      "@maude(analysis = \"simulation\", rewrites = 1)",
      """
      @maudeEnv(numberProcessors = 4)
      @maude(analysis = "simulation", rewrites = 1)
      """,
      """
      @maude(analysis = "simulation", rewrites = 1)
      @maudeEnv(minExtime = 2, maxExtime = 3, numberProcessors = 2)
      @maude(analysis = "simulation", timeBound = 10 usec)
      """,
      """
      @maudeEnv(minExtime = 0, maxExtime = 0)
      @maude(analysis = "simulation", timeBound = 0)
      """
    };
    long[] minimums = {0, 0, 2_000_000, 0};
    long[] maximums = {0, 0, 3_000_000, 0};
    int[] processors = {1, 4, 2, 1};
    for (int i = 0; i < settings.length; i++) {
      Files.writeString(
          source,
          """
          target C
          %s
          main reactor ModelTiming {
            state count: int = 0
            reaction(startup) {= self->count = 1; =}
          }
          """
              .formatted(settings[i]));
      String generated = Files.readString(generateModel(source));
      String minimumEquation = "eq minExtime = " + minimums[i] + " .";
      String maximumEquation = "eq maxExtime = " + maximums[i] + " .";
      assertEquals(
          1, generated.lines().filter(line -> line.trim().equals(minimumEquation)).count());
      assertEquals(
          1, generated.lines().filter(line -> line.trim().equals(maximumEquation)).count());
      assertEquals(
          1, generated.lines().filter(line -> line.trim().equals("[physicalTime: 0]")).count());
      assertTrue(generated.contains("[numberProcessors: " + processors[i] + "]"));
      assertFalse(generated.contains("[logicalTime:"));
      assertFalse(generated.contains("exTime "));
    }
  }

  @Test
  void emitsReactionExecutionOverridesWithoutReplacingInheritance() throws IOException {
    Path source = Files.createDirectories(tempDir.resolve("src")).resolve("ExecutionOverrides.lf");
    Files.writeString(
        source,
        """
        target C
        reactor Worker {
          state inherited: int = 0
          state instantaneous: int = 0
          state timed: int = 0
          reaction(startup) {= self->inherited = 1; =}
          @maudeExecTime(minExtime = 0, maxExtime = 0)
          reaction(startup) {= self->instantaneous = 1; =}
          @maudeExecTime(minExtime = 500 nsec, maxExtime = 1)
          reaction(startup) {= self->timed = 1; =}
        }
        @maudeEnv(minExtime = 2 usec, maxExtime = 3 usec)
        @maude(analysis = "simulation", rewrites = 1)
        main reactor ExecutionOverrides {
          left = new Worker()
          right = new Worker()
        }
        """);
    String generated = Files.readString(generateModel(source));
    assertTrue(generated.contains("eq minExtime = 2000 ."));
    assertTrue(generated.contains("eq maxExtime = 3000 ."));
    String compact = generated.replaceAll("\\s+", " ");
    for (String instance : List.of("left", "right")) {
      String prefix = "ExecutionOverrides." + instance + ".m-sv.";
      assertTrue(compact.contains("(" + prefix + "inherited := [1]) })"));
      assertTrue(compact.contains("(" + prefix + "instantaneous := [1]) } exTime 0 0)"));
      assertTrue(compact.contains("(" + prefix + "timed := [1]) } exTime 500 1000000)"));
    }
    assertEquals(4, generated.lines().filter(line -> line.contains("exTime ")).count());
  }

  @Test
  void emitsInstanceResolvedDeadlinesAndScopedHandlers() throws IOException {
    Path source = Files.createDirectories(tempDir.resolve("src")).resolve("Deadlines.lf");
    Files.writeString(
        source,
        """
        target C
        reactor Worker(delay: time = 1 nsec) {
          state result: int = 0
          output out: int
          @maudeExecTime(minExtime = 0, maxExtime = 2 nsec)
          reaction(startup) -> out {=
            self->result = 1;
            lf_set(out, self->result);
          =} deadline(delay) {=
            self->result = 2;
            lf_set(out, self->result);
          =}
          reaction(startup) {= self->result = 3; =}
        }
        @maude(analysis = "simulation", timeBound = 10 nsec)
        main reactor Deadlines {
          left = new Worker(delay = 2 nsec)
          right = new Worker(delay = 3 usec)
          reaction(startup) {==} deadline(1 week) {==}
        }
        """);
    String generated = Files.readString(generateModel(source));
    assertEquals(3, generated.lines().filter(line -> line.contains("} deadline ")).count());
    assertTrue(
        generated
            .replaceAll("\\s+", " ")
            .contains("} deadline 604800000000000 { (Deadlines.m-dl.1 := [true]) })"));
    for (String instance : List.of("left", "right")) {
      String delay = instance.equals("left") ? "2" : "3000";
      String flag = "Deadlines." + instance + ".m-dl.1";
      assertTrue(generated.contains("op " + flag + " : -> BVarId [ctor] ."));
      assertTrue(generated.contains("( " + flag + " |-> [false] )"));
      assertFalse(generated.contains("Deadlines." + instance + ".m-dl.2"));
      String clause = "} deadline " + delay + " {";
      int start = generated.indexOf(clause);
      assertTrue(start >= 0);
      int end = generated.indexOf("} exTime 0 2)", start);
      assertTrue(end > start);
      String handler = generated.substring(start + clause.length(), end).stripLeading();
      assertTrue(handler.startsWith("(" + flag + " := [true]) ;"));
      assertTrue(handler.contains("Deadlines." + instance + ".m-sv.result"));
      assertTrue(handler.contains("Deadlines." + instance + ".m-out.out"));
      assertTrue(handler.contains("[2]"));
    }
    assertFalse(generated.contains("deadline INF"));
  }

  @Test
  void marksDeadlineMissesForEmptyAndNestedHandlers() throws IOException {
    Path source = Files.createDirectories(tempDir.resolve("src")).resolve("EmptyDeadline.lf");
    Files.writeString(
        source,
        """
        target C
        @maude(analysis = "simulation", rewrites = 1)
        main reactor EmptyDeadline {
          reaction(startup) {= /* No work. */ =}
            deadline(1 nsec) {= // No recovery needed.
            =}
          reaction(startup) {= {} =}
            deadline(2 nsec) {= if (true) { /* No recovery. */ } =}
        }
        """);
    String generated = Files.readString(generateModel(source)).replaceAll("\\s+", " ");
    assertTrue(
        generated.contains(
            "state : ( EmptyDeadline.m-dl.1 |-> [false] ); ( EmptyDeadline.m-dl.2 |-> [false] )"),
        generated);
    assertTrue(
        generated.contains("do { skip } deadline 1 { (EmptyDeadline.m-dl.1 := [true]) })"),
        generated);
    assertTrue(
        generated.contains(
            "do { skip } deadline 2 { (EmptyDeadline.m-dl.2 := [true]) ;"
                + " if ([true]) then (skip) fi })"),
        generated);
    assertFalse(generated.contains("null"), generated);
  }

  @Test
  void schedulabilityProducesGoodAndMissedDeadlineTraces() throws Exception {
    Path maude = requiredEnvironmentFile("MAUDE_BASE", "maude", true);
    Path lfMain = requiredEnvironmentFile("LF_MAUDE_BASE", "lf-main-concrete.maude", false);
    Path source = Files.createDirectories(tempDir.resolve("src")).resolve("Schedule.lf");
    Files.writeString(source, """
        target C
        reactor Source {
          output out: int
          reaction(startup) -> out {= lf_set(out, 1); =}
        }
        reactor Worker {
          input triggerPort: int
          reaction(triggerPort) {==} deadline(2 nsec) {==}
        }
        @maudeEnv(minExtime = 2 nsec, maxExtime = 3 nsec)
        @maude(analysis = "schedulability", timeBound = 6 nsec, goal = "find good schedule")
        @maude(analysis = "schedulability", timeBound = 6 nsec, goal = "any deadline missed")
        @maude(analysis = "schedulability", timeBound = 6 nsec, goal = "deadlineMissed in b.1")
        main reactor Schedule {
          b = new Worker()
          producer = new Source()
          producer.out -> b.triggerPort
        }
        """);
    Path model = generateModel(source);
    Files.writeString(model, "\nquit\n", java.nio.file.StandardOpenOption.APPEND);
    String output = executeMaude(maude, lfMain, model);
    assertTrue(output.contains("counterexample"), output);
    assertEquals(2, output.lines().filter(line -> line.startsWith("result SearchOutput:")).count(), output);
    assertFalse(output.contains("No Solution"), output);
    assertTrue(output.contains("duration"), output);
  }

  @Test
  void declaredDeadlinesDispatchAgainstBackend() throws Exception {
    Path maude = requiredEnvironmentFile("MAUDE_BASE", "maude", true);
    Path lfMain = requiredEnvironmentFile("LF_MAUDE_BASE", "lf-main-concrete.maude", false);
    String generated =
        Files.readString(generateModel(Path.of("test/Maude/generation-only/src/TwoTimelines.lf")));

    // Exercise the generated reaction declarations independently of the backend's
    // analysis modules, whose names and execution strategies vary between versions.
    String representation = generated.substring(0, generated.indexOf("endom") + "endom".length());
    Path model = tempDir.resolve("DeadlineDispatch.maude");
    Files.writeString(
        model,
        representation
            + """

omod DEADLINE-DISPATCH is
  including TWOTIMELINES .
  including EXECUTE-STEP .
  op observedResult : ReactorOutputsFutureevents Value Value -> Bool .
  eq observedResult(result(
    < TwoTimelines : Reactor |
      state : (TwoTimelines.m-sv.result |-> V:Value)
        ; (TwoTimelines.m-dl.2 |-> FLAG:Value) ; RS:ReactorState >,
    E:Events, Q:EQueue, B:BoolValue), EXPECTED:Value, MISSED:Value)
    = (V:Value == EXPECTED:Value) and (FLAG:Value == MISSED:Value) .
  op run : Configuration Time Time Value Value -> Bool .
  eq run(R:Object, LT:Time, PT:Time, EXPECTED:Value, MISSED:Value) = observedResult(
    executeReaction(R:Object, 2, empty, empty, empty, LT:Time, PT:Time),
    EXPECTED:Value, MISSED:Value) .
endom

--- Logical time is 10; the declared relative deadline is 1.
red in DEADLINE-DISPATCH : run(addReactionIndices(init), 10, 10, [1], [false]) .
red in DEADLINE-DISPATCH : run(addReactionIndices(init), 10, 11, [1], [false]) .
red in DEADLINE-DISPATCH : run(addReactionIndices(init), 10, 12, [2], [true]) .
quit
""");
    String output = executeMaude(maude, lfMain, model);
    assertEquals(
        3, output.lines().filter(line -> line.equals("result Bool: true")).count(), output);
  }

  @Test
  void rejectsZeroAndOverflowingDeclaredDeadlines() throws IOException {
    Path source = Files.createDirectories(tempDir.resolve("src")).resolve("InvalidDeadline.lf");
    for (String delay : List.of("0", "2147483647 weeks")) {
      Files.writeString(
          source,
          """
          target C
          reactor Worker(delay: time = 1 nsec) {
            reaction(startup) {==} deadline(delay) {==}
          }
          @maude(analysis = "simulation", rewrites = 1)
          main reactor InvalidDeadline {
            worker = new Worker(delay = %s)
          }
          """
              .formatted(delay));
      var error = assertThrows(IllegalArgumentException.class, () -> generateModel(source));
      assertTrue(
          error.getMessage().contains(delay.equals("0") ? "deadline(0)" : "overflows nanoseconds"));
    }
  }

  @Test
  void rejectsMaudeAnnotationsForNonCTargets() throws IOException {
    for (Target target : List.of(Target.Python, Target.CCPP)) {
      String reactorName = "Unsupported" + target.getDisplayName();
      Path source = tempDir.resolve(reactorName + ".lf");
      Files.writeString(
          source,
          """
          target %s

          @maude(analysis="simulation", timeBound=1, rewrites=1)
          @maudePhysAct(
            inReactor="%s",
            name="sensor",
            vals="{1}",
            period=1,
            timeNonDet=false
          )
          main reactor %s {
            physical action sensor: int
          }
          """
              .formatted(target.getDisplayName(), reactorName, reactorName));

      var result =
          runVerificationHook(
              source, "unsupported-" + target.getDirectoryName().toLowerCase(), false);

      assertTrue(
          result.context().getErrorReporter().getErrorsOccurred(),
          () -> "Maude annotations on target " + target + " should report an error");
      assertFalse(
          Files.exists(result.generatedModel()),
          () -> "A Maude model should not be generated for target " + target);
    }
  }

  @Test
  void verificationUsesResolvedDependencies() throws IOException {
    requiredEnvironmentFile("LF_MAUDE_BASE", "lf-main-concrete.maude", false);
    Path source = SOURCE_DIR.resolve("MainReactorComponents.lf");

    var result = runVerificationHook(source, "verification-enabled", true);

    assertTrue(Files.isRegularFile(result.generatedModel()));
    assertFalse(
        result.context().getErrorReporter().getErrorsOccurred(),
        "Verification should use the configured Maude dependencies");
  }

  @Test
  void goldenModelsExecuteSuccessfully() throws Exception {
    Path maude = requiredEnvironmentFile("MAUDE_BASE", "maude", true);
    Path lfMain = requiredEnvironmentFile("LF_MAUDE_BASE", "lf-main-concrete.maude", false);

    for (Path golden : filesWithExtension(EXPECTED_DIR, ".maude")) {
      String model = Files.readString(golden);
      String output = executeMaude(maude, lfMain, golden);

      assertResultCount(
          model,
          output,
          "red in MODELCHECKER-",
          line -> line.equals("result Bool: true"),
          "LTL analysis",
          golden);
      assertResultCount(
          model,
          output,
          "search [1] in ANALYSIS-",
          line -> line.startsWith("Solution 1 "),
          "reachability analysis",
          golden);
      assertResultCount(
          model,
          output,
          "rew ",
          line -> line.startsWith("result ClockedSystem:"),
          "simulation",
          golden);
    }
  }

  private static String executeMaude(Path maude, Path lfMain, Path model) throws Exception {
    Process process =
        new ProcessBuilder(maude.toString(), lfMain.toString(), model.toAbsolutePath().toString())
            .directory(model.toAbsolutePath().getParent().toFile())
            .redirectErrorStream(true)
            .start();
    boolean completed = process.waitFor(30, TimeUnit.SECONDS);
    if (!completed) process.destroyForcibly();
    assertTrue(completed, () -> "Maude timed out while executing " + model);
    String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    assertEquals(0, process.exitValue(), () -> "Maude failed for " + model + "\n" + output);
    assertFalse(
        output.contains("Warning:") || output.contains("Error:"),
        () -> "Maude reported a diagnostic for " + model + "\n" + output);
    return output;
  }

  private Path generateModel(Path source) throws IOException {
    Resource resource = FileConfig.getResource(source.toFile(), resourceSetProvider);
    assertTrue(resource.getErrors().isEmpty(), () -> "Could not parse " + source);

    fileAccess.setOutputPath(tempDir.resolve(stem(source)).resolve("src-gen").toString());
    var reporter = new RecordingMessageReporter();
    var context =
        new MainContext(
            LFGeneratorContext.Mode.STANDALONE,
            CancelIndicator.NullImpl,
            (message, completion) -> {},
            GeneratorArguments.none(),
            resource,
            fileAccess,
            ignored -> reporter);
    Reactor main = ASTUtils.getMainReactor(resource).orElseThrow();
    var generator =
        new MaudeGenerator(context, attributes(main, "maude"), attributes(main, "maudePhysAct"));
    generator.doGenerate(resource, context);

    assertFalse(context.getErrorReporter().getErrorsOccurred(), "Maude generation reported errors");
    if (source.getFileName().toString().equals("ActionTiming.lf")) {
      assertFalse(
          reporter.warnings.stream().anyMatch(message -> message.contains("currently ignores")),
          "Minimum spacing is supported by the backend");
    }
    return context.getFileConfig().getModelGenPath().resolve(stem(source) + ".maude");
  }

  private VerificationHookResult runVerificationHook(
      Path source, String outputDirectory, boolean verify) throws IOException {
    Resource resource = FileConfig.getResource(source.toFile(), resourceSetProvider);
    assertTrue(resource.getErrors().isEmpty(), () -> "Could not parse " + source);

    fileAccess.setOutputPath(tempDir.resolve(outputDirectory).resolve("src-gen").toString());
    var context =
        new MainContext(
            LFGeneratorContext.Mode.STANDALONE, resource, fileAccess, CancelIndicator.NullImpl);
    VerifyProperty.INSTANCE.override(context.getTargetConfig(), verify);

    var generator = new VerificationHookGenerator(context);
    generator.runVerifierIfPropertiesDetected(resource);

    Path generatedModel =
        context.getFileConfig().getModelGenPath().resolve(stem(source) + ".maude");
    return new VerificationHookResult(context, generatedModel);
  }

  private static void assertResultCount(
      String model,
      String output,
      String commandPrefix,
      Predicate<String> successfulResult,
      String analysis,
      Path golden) {
    long expected = model.lines().filter(line -> line.startsWith(commandPrefix)).count();
    long actual = output.lines().filter(successfulResult).count();
    assertEquals(
        expected, actual, () -> "Not every " + analysis + " passed for " + golden + "\n" + output);
  }

  private static List<Attribute> attributes(Reactor reactor, String name) {
    return AttributeUtils.getAttributes(reactor).stream()
        .filter(attribute -> name.equals(attribute.getAttrName()))
        .toList();
  }

  private record VerificationHookResult(MainContext context, Path generatedModel) {}

  private static final class RecordingMessageReporter extends DefaultMessageReporter {

    private final List<String> warnings = new java.util.ArrayList<>();

    @Override
    protected void reportOnNode(
        EObject node, EStructuralFeature feature, DiagnosticSeverity severity, String message) {
      if (severity == DiagnosticSeverity.Warning) {
        warnings.add(message);
      }
      super.reportOnNode(node, feature, severity, message);
    }
  }

  private static final class VerificationHookGenerator extends GeneratorBase {

    private VerificationHookGenerator(LFGeneratorContext context) {
      super(context);
    }

    private void runVerifierIfPropertiesDetected(Resource resource) {
      super.runVerifierIfPropertiesDetected(resource, context);
    }

    @Override
    public TargetTypes getTargetTypes() {
      return new CTypes();
    }

    @Override
    protected DockerGenerator getDockerGenerator(LFGeneratorContext context) {
      throw new UnsupportedOperationException();
    }

    @Override
    public Target getTarget() {
      return targetConfig.target;
    }
  }

  private static List<Path> filesWithExtension(Path directory, String extension)
      throws IOException {
    assertTrue(Files.isDirectory(directory), () -> "Missing regression directory " + directory);
    try (var files = Files.list(directory)) {
      return files
          .filter(Files::isRegularFile)
          .filter(path -> path.getFileName().toString().endsWith(extension))
          .sorted()
          .toList();
    }
  }

  private static String stem(Path path) {
    String filename = path.getFileName().toString();
    return filename.substring(0, filename.lastIndexOf('.'));
  }

  private static String normalize(String text) {
    return text.lines().map(String::stripTrailing).collect(Collectors.joining("\n"));
  }

  private static Path requiredEnvironmentFile(
      String variable, String filename, boolean executable) {
    String base = System.getenv(variable);
    assumeTrue(base != null && !base.isBlank(), variable + " is not set");

    Path file = Path.of(base).resolve(filename);
    assumeTrue(Files.isRegularFile(file), () -> "Missing " + file);
    if (executable) {
      assumeTrue(Files.isExecutable(file), () -> file + " is not executable");
    } else {
      assumeTrue(Files.isReadable(file), () -> file + " is not readable");
    }
    return file.toAbsolutePath();
  }
}
