package org.lflang.analyses.maude;

import static org.junit.jupiter.api.Assertions.*;

import com.google.inject.Inject;
import org.eclipse.xtext.testing.InjectWith;
import org.eclipse.xtext.testing.extensions.InjectionExtension;
import org.eclipse.xtext.testing.util.ParseHelper;
import org.eclipse.xtext.testing.validation.ValidationTestHelper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.lflang.AttributeUtils;
import org.lflang.lf.LfPackage;
import org.lflang.lf.Model;
import org.lflang.tests.LFInjectorProvider;

@ExtendWith(InjectionExtension.class)
@InjectWith(LFInjectorProvider.class)
class MaudeTimingValidationTest {
  @Inject ParseHelper<Model> parser;
  @Inject ValidationTestHelper validator;

  private Model parse(String source) throws Exception {
    Model model = parser.parse(source);
    assertTrue(model.eResource().getErrors().isEmpty(), model.eResource().getErrors().toString());
    return model;
  }

  @Test
  void semanticsDefaultsAndAcceptsBothValues() throws Exception {
    Model model =
        parse(
            """
            target C
            @maude(analysis = "simulation", rewrites = 1)
            @maude(analysis = "simulation", rewrites = 1, semantics = "logicaltime")
            @maude(analysis = "simulation", rewrites = 1, semantics = "smallstep")
            @maude(analysis = "simulation", rewrites = 1, semantics = "smallstep")
            main reactor {}
            """);
    validator.assertNoErrors(model);
    var attributes = model.getReactors().get(0).getAttributes();
    assertEquals(MaudeSemantics.LOGICALTIME, MaudeSemantics.from(attributes.get(0)));
    assertEquals(MaudeSemantics.LOGICALTIME, MaudeSemantics.from(attributes.get(1)));
    assertEquals(MaudeSemantics.SMALLSTEP, MaudeSemantics.from(attributes.get(2)));
    assertEquals(MaudeSemantics.SMALLSTEP, MaudeSemantics.from(attributes.get(3)));
  }

  @Test
  void resolvesSharedSettingsAndPreservesZeroOverride() throws Exception {
    Model model =
        parse(
            """
target C
@maude(analysis = "reachability", timeBound = 10 nsec)
@maudeEnv(minExtime = 1 usec, maxExtime = 2 usec, numberProcessors = 2)
@maude(analysis = "ltl", timeBound = 10)
@maude(analysis = "simulation", timeBound = 10)
main reactor {
  @maudeExecTime(minExtime = 0, maxExtime = 0 nsec)
  reaction(startup) {==}
  reaction(shutdown) {==}
}
""");
    validator.assertNoErrors(model);
    var main = model.getReactors().get(0);
    assertEquals(
        new MaudeConfiguration(new MaudeExecutionTime(1000, 2000), 2),
        MaudeTiming.configuration(AttributeUtils.findAttributeByName(main, "maudeEnv")));
    assertEquals(
        new MaudeExecutionTime(0, 0),
        MaudeTiming.executionTime(main.getReactions().get(0).getAttributes().get(0)).orElseThrow());
  }

  @Test
  void defaultsAndInlineBounds() {
    assertEquals(
        new MaudeConfiguration(new MaudeExecutionTime(0, 0), 1),
        MaudeTiming.configuration(null));
    assertEquals(10_000_000L, MaudeTiming.timeBound("10"));
    assertEquals(10L, MaudeTiming.timeBound("10 nsec"));
    assertEquals(0L, MaudeTiming.timeBound("0"));
    assertEquals(604_800_000_000_000L, MaudeTiming.timeBound("1 week"));
  }

  @Test
  void acceptsRewriteLimitedSimulation() throws Exception {
    Model model =
        parse("target C\n@maude(analysis = \"simulation\", rewrites = 10)\nmain reactor {}");
    validator.assertNoErrors(model);
    assertTrue(
        MaudeAnalysisBound.toMaude(model.getReactors().get(0).getAttributes().get(0)).isEmpty());
  }

  @ParameterizedTest
  @CsvSource({"reachability", "ltl"})
  void requiresBoundForEveryAnalysis(String analysis) throws Exception {
    Model model =
        parse("target C\n@maude(analysis = \"" + analysis + "\", rewrites = 10)\nmain reactor {}");
    var issues =
        validator.validate(model).stream()
            .filter(i -> i.getMessage().contains("requires an explicit finite timeBound"))
            .toList();
    assertEquals(1, issues.size());
    assertEquals(2, issues.get(0).getLineNumber());
    assertThrows(
        IllegalArgumentException.class,
        () -> MaudeAnalysisBound.toMaude(model.getReactors().get(0).getAttributes().get(0)));
  }

  @ParameterizedTest
  @CsvSource({"reachability", "ltl", "simulation"})
  void acceptsZeroAndDoesNotInheritAnalysisBounds(String analysis) throws Exception {
    Model model =
        parse("target C\n@maude(analysis = \"" + analysis + "\", timeBound = 0)\nmain reactor {}");
    validator.assertNoErrors(model);
    assertEquals(
        java.util.Optional.of("0"),
        MaudeAnalysisBound.toMaude(model.getReactors().get(0).getAttributes().get(0)));
    Model repeated =
        parse(
            "target C\n@maude(analysis = \""
                + analysis
                + "\", timeBound = 1 nsec)\n@maude(analysis = \""
                + analysis
                + "\")\nmain reactor {}");
    var issues =
        validator.validate(repeated).stream()
            .filter(i -> i.getMessage().contains("requires an explicit finite timeBound"))
            .toList();
    assertEquals(1, issues.size());
    assertEquals(3, issues.get(0).getLineNumber());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "minExtime = 1 nsec | supplied together",
        "maxExtime = 1 nsec | supplied together",
        "minExtime = 2 usec, maxExtime = 1999 nsec | must not exceed",
        "minExtime = 1, maxExtime = 999 usec | must not exceed",
        "minExtime = -1 nsec, maxExtime = 0 | greater than or equal to 0",
        "minExtime = 0, maxExtime = 9223372036854775807 sec | overflows nanoseconds",
        "minExtime = 0, maxExtime = 9223372036854775807 | overflows nanoseconds",
        "numberProcessors = 0 | greater than 0",
        "numberProcessors = -1 | greater than 0",
        "numberProcessors = 2147483648 | integer between"
      })
  void rejectsInvalidEnvironmentSettings(String settings, String diagnostic) throws Exception {
    validator.assertError(
        parse("target C\n@maudeEnv(" + settings + ")\nmain reactor {}"),
        LfPackage.eINSTANCE.getAttribute(),
        null,
        diagnostic);
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "minExtime = 0 | unknown attribute parameter",
        "maxExtime = 0 | unknown attribute parameter",
        "numberProcessors = 2 | unknown attribute parameter",
        "timeBound = -1 | greater than or equal to 0",
        "timeBound = 9223372036854775807 | overflows nanoseconds",
        "timeBound = 1 fortnight | Unknown timeBound unit",
        "rewrites = 0 | rewrites must be a positive integer",
        "rewrites = -1 | rewrites must be a positive integer",
        "rewrites = 2147483648 | rewrites must be a positive integer",
        "timeBoundUnit = \"nsec\" | unknown attribute parameter",
        "semantics = \"other\" | semantics must be logicaltime or smallstep"
      })
  void rejectsInvalidAnalysisSettings(String settings, String diagnostic) throws Exception {
    validator.assertError(
        parse("target C\n@maude(analysis = \"simulation\", " + settings + ")\nmain reactor {}"),
        LfPackage.eINSTANCE.getAttribute(),
        null,
        diagnostic);
  }

  @Test
  void reportsDuplicateEnvironmentOnLaterAnnotation() throws Exception {
    Model model =
        parse(
            """
            target C
            @maudeEnv(numberProcessors = 2)
            @maudeEnv(numberProcessors = 2)
            main reactor {}
            """);
    var issues =
        validator.validate(model).stream()
            .filter(i -> i.getMessage().contains("Duplicate @maudeEnv"))
            .toList();
    assertEquals(1, issues.size());
    assertEquals(3, issues.get(0).getLineNumber());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      value = {
        "target C @maude(analysis = \"simulation\") reactor Worker {} main reactor {} | only"
            + " allowed on the main reactor",
        "target C main reactor { @maude(analysis = \"simulation\") reaction(startup) {==} } | only"
            + " allowed on the main reactor",
        "target C @maudeEnv(numberProcessors = 2) reactor Worker {} main reactor {} | only"
            + " allowed on the main reactor",
        "target C main reactor { @maudeEnv(numberProcessors = 2) reaction(startup) {==} } | only"
            + " allowed on the main reactor",
        "target Python @maudeEnv(numberProcessors = 2) main reactor {} | only supported with"
            + " target C",
        "target C @maudeExecTime(minExtime = 0, maxExtime = 0) main reactor {} | only allowed on a"
            + " reaction",
        "target C main reactor { @maudeExecTime(minExtime = 0, maxExtime = 0)"
            + " @maudeExecTime(minExtime = 0, maxExtime = 0) reaction(startup) {==} } | Duplicate"
            + " @maudeExecTime",
        "target Python @maude(analysis = \"simulation\") main reactor {} | only supported with"
            + " target C",
        "target Python main reactor { @maudeExecTime(minExtime = 0, maxExtime = 0)"
            + " reaction(startup) {==} } | only supported with target C"
      })
  void checksPlacementAndTarget(String source, String diagnostic) throws Exception {
    validator.assertError(parse(source), LfPackage.eINSTANCE.getAttribute(), null, diagnostic);
  }
}
