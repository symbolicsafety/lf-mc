/*
 * Copyright (c) 2022, TU Dresden.
 *
 * Redistribution and use in source and binary forms, with or without modification,
 * are permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice,
 *    this list of conditions and the following disclaimer.
 *
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 *    this list of conditions and the following disclaimer in the documentation
 *    and/or other materials provided with the distribution.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND ANY
 * EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF
 * MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL
 * THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL,
 * SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO,
 * PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
 * INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT,
 * STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF
 * THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */

package org.lflang.cli;

import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.CoreMatchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.lflang.cli.TestUtils.TempDirBuilder.dirBuilder;
import static org.lflang.cli.TestUtils.TempDirChecker.dirChecker;
import static org.lflang.cli.TestUtils.isDirectory;
import static org.lflang.cli.TestUtils.isRegularFile;

import com.google.gson.JsonParser;
import com.google.inject.Injector;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lflang.LocalStrings;
import org.lflang.cli.TestUtils.TempDirBuilder;
import org.lflang.generator.GeneratorArguments;
import org.lflang.target.property.BuildTypeProperty;
import org.lflang.target.property.CompilerProperty;
import org.lflang.target.property.LoggingProperty;
import org.lflang.target.property.NoCompileProperty;
import org.lflang.target.property.PrintStatisticsProperty;
import org.lflang.target.property.RuntimeVersionProperty;
import org.lflang.target.property.SchedulerProperty;
import org.lflang.target.property.SingleThreadedProperty;
import org.lflang.target.property.TargetProperty;
import org.lflang.target.property.type.BuildTypeType.BuildType;
import org.lflang.target.property.type.LoggingType.LogLevel;
import org.lflang.target.property.type.SchedulerType.Scheduler;

/**
 * @author Clément Fournier
 * @author Atharva Patil
 */
public class LfcCliTest {

  LfcTestFixture lfcTester = new LfcTestFixture();

  static final String LF_PYTHON_FILE =
      """
      target Python
      main reactor {
          reaction(startup) {==}
      }
      """;

  static final String JSON_STRING =
      """
      {
          "src": "src/File.lf",
          "out": "src",
          "properties": {
              "build-type": "Release",
              "clean": true,
              "compiler": "gcc",
              "external-runtime-path": "src",
              "federated": true,
              "logging": "info",
              "lint": true,
              "no-compile": true,
              "print-statistics": true,
              "quiet": true,
              "rti": "path/to/rti",
              "runtime-version": "rs",
              "scheduler": "GEDF_NP",
              "single-threaded": true
          }
      }
      """;

  @Test
  public void testHelpArg() {
    lfcTester
        .run("--help", "--version")
        .verify(
            result -> {
              result.checkOk();
              result.checkNoErrorOutput();
              result.checkStdOut(containsString("Usage:"));
              result.checkStdOut(containsString("lfc"));
            });
  }

  @Test
  public void testMutuallyExclusiveCliArgs() {
    lfcTester
        .run("File.lf", "--json", JSON_STRING)
        .verify(
            result -> {
              result.checkStdErr(containsString("are mutually exclusive (specify only one)"));
              result.checkFailed();
            });

    lfcTester
        .run("File.lf", "--json-file", "test.json")
        .verify(
            result -> {
              result.checkStdErr(containsString("are mutually exclusive (specify only one)"));
              result.checkFailed();
            });

    lfcTester
        .run("--json", JSON_STRING, "--json-file", "test.json")
        .verify(
            result -> {
              result.checkStdErr(containsString("are mutually exclusive (specify only one)"));
              result.checkFailed();
            });

    lfcTester
        .run("File.lf", "--single-threaded", "--workers", "1")
        .verify(
            result -> {
              result.checkStdErr(containsString("are mutually exclusive (specify only one)"));
              result.checkFailed();
            });
  }

  @Test
  public void testVersion() {
    lfcTester
        .run("--version")
        .verify(
            result -> {
              result.checkOk();
              result.checkNoErrorOutput();
              result.checkStdOut(equalTo("lfc " + LocalStrings.VERSION + System.lineSeparator()));
            });
  }

  @Test
  public void testWrongCliArg() {
    lfcTester
        .run("--notanargument", "File.lf")
        .verify(
            result -> {
              result.checkStdErr(containsString("Unknown option: '--notanargument'"));
              result.checkFailed();
            });
  }

  @Test
  public void testInvalidArgs(@TempDir Path tempDir) throws IOException {
    dirBuilder(tempDir).file("src/File.lf", LF_PYTHON_FILE);
    LfcOneShotTestFixture fixture = new LfcOneShotTestFixture();

    // Invalid src file.
    fixture
        .run(tempDir, "unknown.lf")
        .verify(
            result -> {
              result.checkStdErr(containsString("No such file or directory."));
              result.checkFailed();
            });

    // Invalid output path.
    fixture
        .run(tempDir, "--output-path", "unknown/output/path", "src/File.lf")
        .verify(
            result -> {
              result.checkStdErr(containsString("Output location does not exist."));
              result.checkFailed();
            });

    // Invalid build type.
    fixture
        .run(tempDir, "--build-type", "unknown-build-type", "src/File.lf")
        .verify(
            result -> {
              result.checkStdErr(containsString("Invalid build type."));
              result.checkFailed();
            });

    // Invalid logging level.
    fixture
        .run(tempDir, "--logging", "unknown_level", "src/File.lf")
        .verify(
            result -> {
              result.checkStdErr(containsString("Invalid log level."));
              result.checkFailed();
            });

    // Invalid RTI path.
    fixture
        .run(tempDir, "--rti", "unknown/rti/path", "src/File.lf")
        .verify(
            result -> {
              result.checkStdErr(containsString("Invalid RTI path."));
              result.checkFailed();
            });

    // Invalid scheduler.
    fixture
        .run(tempDir, "--scheduler", "unknown-scheduler", "src/File.lf")
        .verify(
            result -> {
              result.checkStdErr(containsString("Invalid scheduler."));
              result.checkFailed();
            });

    // Invalid workers.
    fixture
        .run(tempDir, "--workers", "notaninteger", "src/File.lf")
        .verify(
            result -> {
              result.checkStdErr(containsString("Invalid value for option '--workers'"));
              result.checkStdErr(containsString("is not an int"));
              result.checkFailed();
            });
  }

  @Test
  public void testGenInSrcDir(@TempDir Path tempDir) throws IOException {
    dirBuilder(tempDir).file("src/File.lf", LF_PYTHON_FILE);

    lfcTester
        .run(tempDir, "src/File.lf", "--no-compile")
        .verify(
            result -> {
              result.checkOk();
              dirChecker(tempDir)
                  .check("src-gen", isDirectory())
                  .check("bin", isDirectory())
                  .check("src-gen/File/File.py", isRegularFile());
            });
  }

  @Test
  void normalizesMaudeTimeAtEveryUse(@TempDir Path tempDir) throws IOException {
    dirBuilder(tempDir)
        .file(
            "src/Timed.lf",
            """
            target C
            reactor Source {
              output value: int
              reaction(startup) -> value {= lf_set(value, 1); =}
            }
            reactor Sink { input value: int }
            @maudeEnv(minExtime = 2, maxExtime = 3, numberProcessors = 2)
            @maudePhysAct(inReactor = "Timed", name = "sample", vals = "0", period = 4)
            @maude(analysis = "simulation", rewrites = 8)
            @maude(analysis = "ltl", timeBound = 12, goal = "<> (remainingTime 1 msec)")
            main reactor Timed {
              source = new Source()
              sink = new Sink()
              source.value -> sink.value after 5 msec
              timer tick(6 msec, 7 msec)
              logical action work(8 msec, 9 msec, "drop"): int
              physical action sample: int
              @maudeExecTime(minExtime = 0, maxExtime = 2 msec)
              reaction(tick) -> work {= lf_schedule_int(work, MSEC(3), 2000000); =}
              reaction(work) {==} deadline(10 msec) {==}
            }
            """);
    Path model = tempDir.resolve("mod-gen/Timed/Timed.maude");
    lfcTester.run(tempDir, "--no-compile", "src/Timed.lf").verify(result -> result.checkOk());
    String unscaled = Files.readString(model);
    assertTrue(unscaled.contains("offset : 6000000, period : 7000000"));
    Path cSource = tempDir.resolve("src-gen/Timed/_timed_main.c");
    String cCode = Files.readString(cSource);

    lfcTester
        .run(tempDir, "--no-compile", "--maude-normalize-time", "src/Timed.lf")
        .verify(result -> result.checkOk());
    String normalized = Files.readString(model);
    for (String expected :
        new String[] {
          "--- Maude time unit: 1000000 ns",
          "eq minExtime = 2 .",
          "eq maxExtime = 3 .",
          "[numberProcessors: 2]",
          "leftOfPeriod : 4, period : 4",
          " -- 5 --> ",
          "offset : 6, period : 7",
          "minDelay : 8, minSpacing : 9",
          ", [3], [2000000])",
          "deadline 10",
          "exTime 0 2",
          "rew [8]",
          "eq timeBound = 12 .",
          "remainingTime 1)"
        }) {
      assertTrue(normalized.contains(expected), () -> "Missing " + expected);
    }
    assertEquals(cCode, Files.readString(cSource));
  }

  @Test
  void normalizesExecutionBoundsToCommonDecimalUnit(@TempDir Path tempDir) throws IOException {
    dirBuilder(tempDir)
        .file(
            "src/Timed.lf",
            """
            target C
            @maudeEnv(minExtime = 250 usec, maxExtime = 500 usec)
            @maude(analysis = "simulation", rewrites = 1)
            main reactor Timed { reaction(startup) {==} }
            """);
    lfcTester
        .run(tempDir, "--no-compile", "--maude-normalize-time", "src/Timed.lf")
        .verify(
            result -> {
              result.checkOk();
              result.checkStdErr(containsString("coarsens reaction execution ticks"));
            });
    String model = Files.readString(tempDir.resolve("mod-gen/Timed/Timed.maude"));
    assertTrue(model.contains("--- Maude time unit: 10000 ns"));
    assertTrue(model.contains("eq minExtime = 25 ."));
    assertTrue(model.contains("eq maxExtime = 50 ."));
  }

  // Helper method for comparing argument values in tests testGeneratorArgs,
  // testGeneratorArgsJsonString and testGeneratorArgsJsonFile.
  public void verifyGeneratorArgs(Path tempDir, String[] args) {
    LfcOneShotTestFixture fixture = new LfcOneShotTestFixture();

    fixture
        .run(tempDir, args)
        .verify(
            result -> {
              // Don't validate execution because args are dummy args.
              var genArgs = fixture.lfc.getArgs();
              checkOverrideValue(genArgs, BuildTypeProperty.INSTANCE, BuildType.RELEASE);
              checkOverrideValue(genArgs, CompilerProperty.INSTANCE, "gcc");
              checkOverrideValue(genArgs, LoggingProperty.INSTANCE, LogLevel.INFO);
              checkOverrideValue(genArgs, NoCompileProperty.INSTANCE, true);
              checkOverrideValue(genArgs, PrintStatisticsProperty.INSTANCE, true);
              checkOverrideValue(genArgs, RuntimeVersionProperty.INSTANCE, "rs");
              checkOverrideValue(genArgs, SchedulerProperty.INSTANCE, Scheduler.GEDF_NP);
              checkOverrideValue(genArgs, SingleThreadedProperty.INSTANCE, true);

              assertEquals(true, genArgs.clean());
              assertEquals("src", Path.of(genArgs.externalRuntimeUri()).getFileName().toString());
              assertEquals(true, genArgs.lint());
              assertEquals(true, genArgs.quiet());
              assertEquals(
                  Path.of("path", "to", "rti"),
                  Path.of(new File("").getAbsolutePath()).relativize(Paths.get(genArgs.rti())));
            });
  }

  private void checkOverrideValue(
      GeneratorArguments args, TargetProperty<?, ?> property, Object expected) {
    var value =
        args.overrides().stream()
            .filter(a -> a.property().equals(property))
            .findFirst()
            .get()
            .value();
    assertEquals(expected, value);
  }

  public void verifyJsonGeneratorArgs(Path tempDir, String[] args) {
    LfcOneShotTestFixture fixture = new LfcOneShotTestFixture();

    fixture
        .run(tempDir, args)
        .verify(
            result -> {
              // Don't validate execution because args are dummy args.
              var genArgs = fixture.lfc.getArgs();
              assertEquals(
                  JsonParser.parseString(JSON_STRING).getAsJsonObject(), genArgs.jsonObject());
            });
  }

  @Test
  public void testGeneratorArgs(@TempDir Path tempDir) throws IOException {
    TempDirBuilder dir = dirBuilder(tempDir);
    dir.file("src/File.lf", LF_PYTHON_FILE);
    dir.mkdirs("path//to/rti");

    String[] args = {
      "src/File.lf",
      "--output-path",
      "src",
      "--build-type",
      "Release",
      "--clean",
      "--compiler",
      "gcc",
      "--external-runtime-path",
      "src",
      "--federated",
      "--logging",
      "info",
      "--lint",
      "--no-compile",
      "--print-statistics",
      "--quiet",
      "--rti",
      "path/to/rti",
      "--runtime-version",
      "rs",
      "--scheduler",
      "GEDF_NP",
      "--single-threaded"
    };
    verifyGeneratorArgs(tempDir, args);
  }

  @Test
  public void testGeneratorArgsJsonString(@TempDir Path tempDir) throws IOException {
    TempDirBuilder dir = dirBuilder(tempDir);
    dir.file("src/File.lf", LF_PYTHON_FILE);
    dir.mkdirs("path/to/rti");

    String[] args = {"--json", JSON_STRING};
    verifyJsonGeneratorArgs(tempDir, args);
  }

  @Test
  public void testGeneratorArgsJsonFile(@TempDir Path tempDir) throws IOException {
    TempDirBuilder dir = dirBuilder(tempDir);
    dir.file("src/File.lf", LF_PYTHON_FILE);
    dir.file("src/test.json", JSON_STRING);
    dir.mkdirs("path/to/rti");

    String[] args = {"--json-file", "src/test.json"};
    verifyJsonGeneratorArgs(tempDir, args);
  }

  static class LfcTestFixture extends CliToolTestFixture {

    @Override
    protected void runCliProgram(Io io, String[] args) {
      Lfc.main(io, args);
    }
  }

  static class LfcOneShotTestFixture extends CliToolTestFixture {

    private Lfc lfc;

    @Override
    protected void runCliProgram(Io io, String[] args) {
      // Injector used to obtain Main instance.
      final Injector injector = Lfc.getInjector("lfc", io);
      // Main instance.
      this.lfc = injector.getInstance(Lfc.class);
      lfc.doExecute(io, args);
    }
  }
}
