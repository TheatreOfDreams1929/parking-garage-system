package com.example.parking.ui;

import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

import static io.cucumber.junit.platform.engine.Constants.GLUE_PROPERTY_NAME;
import static io.cucumber.junit.platform.engine.Constants.PLUGIN_PROPERTY_NAME;

/**
 * Runs every .feature file under src/test/resources/features in a real browser.
 * Needs Chrome, so a normal "mvn test" skips this runner (see the surefire excludes in pom.xml);
 * run it with:  mvn test -Pui-tests
 * Only some scenarios:  -Dcucumber.filter.tags="@smoke"
 */
// JUnit Platform Suite: lets Maven discover and run Cucumber like normal tests
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("features")   // folder with the .feature files
// glue = package with the Spring config and the step definitions (ui.steps)
@ConfigurationParameter(key = GLUE_PROPERTY_NAME, value = "com.example.parking.ui")
// plugin = console output + HTML report in target/
@ConfigurationParameter(key = PLUGIN_PROPERTY_NAME, value = "pretty, html:target/cucumber-ui-report.html")
public class RunCucumberUiTest {
}
