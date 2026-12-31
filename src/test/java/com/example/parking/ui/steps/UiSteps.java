package com.example.parking.ui.steps;

import com.example.parking.service.GarageService;
import com.example.parking.ui.pages.GaragePage;
import com.example.parking.ui.support.DriverFactory;
import io.cucumber.java.After;
import io.cucumber.java.Before;
import io.cucumber.java.Scenario;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.TakesScreenshot;
import org.openqa.selenium.WebDriver;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Step definitions for the garage page. Each English sentence in the .feature file maps to one
 * method here, and each method only calls the page object, so a page change is fixed in
 * one place (GaragePage).
 */
public class UiSteps {

    /** Port of the app started by CucumberSpringConfig. */
    @Value("${local.server.port}")
    int port;

    /** Used to reset and seed data quickly, without clicking through the page. */
    @Autowired
    GarageService garage;

    /** Page Object for the current scenario; created in the first Given step. */
    private GaragePage page;

    /** Opens a browser before each scenario (one browser per scenario). */
    @Before
    public void startBrowser() {
        DriverFactory.start();
    }

    /** After each scenario: attach a screenshot to the report if it failed, then close the browser. */
    @After
    public void stopBrowser(Scenario scenario) {
        WebDriver driver = DriverFactory.get();
        if (driver != null && scenario.isFailed()) {
            scenario.attach(((TakesScreenshot) driver).getScreenshotAs(OutputType.BYTES), "image/png", "screenshot");
        }
        DriverFactory.quit();
    }

    // ---------------- Given

    /** Background step: clean data + 20 sample spots, open the page and wait until it has loaded them. */
    @Given("the garage page is open with 20 free spots")
    public void pageIsOpen() {
        garage.reset();
        garage.loadSampleData();
        page = new GaragePage(DriverFactory.get(), "http://localhost:" + port).open();
        page.waitForCounts(20, 0);
    }

    /** Precondition done via the UI; waits for success so the next step starts from a settled page. */
    @Given("car {string} is checked in through the page")
    public void carIsCheckedInThroughThePage(String plate) {
        page.checkIn(plate);
        page.waitForMessage("checked in");
        page.waitForCounts(19, 1);
        page.waitForParkedCar(plate, "F");   // the parked-cars table is redrawn last
    }

    // ---------------- When

    /** Types the plate and clicks "Check in" (no waiting; a Then step checks the outcome). */
    @When("I check in car {string}")
    public void iCheckInCar(String plate) {
        page.checkIn(plate);
    }

    /** Picks the spot in the drop-down before clicking "Check in". */
    @When("I check in car {string} to spot {string}")
    public void iCheckInCarToSpot(String plate, String spotId) {
        page.checkInToSpot(plate, spotId);
    }

    /** Submits the check-in form with the keyboard instead of the button. */
    @When("I type {string} in the plate box and press Enter")
    public void iTypeAndPressEnter(String plate) {
        page.checkInWithEnterKey(plate);
    }

    /** Clicks the check-in button twice quickly, like an impatient user. */
    @When("I double-click Check in for car {string}")
    public void iDoubleClickCheckIn(String plate) {
        page.checkInWithDoubleClick(plate);
    }

    /** Clicks the car's own "Check out" button in the parked-cars table. */
    @When("I check out car {string} from the parked cars table")
    public void iCheckOutFromTable(String plate) {
        // wait for the row first: "F" matches any spot id (they all start with F), i.e. "row has a spot"
        page.waitForParkedCar(plate, "F");
        page.checkOutFromTable(plate);
    }

    /** Uses the separate check-out form (plate box + button) instead of the table button. */
    @When("I check out car {string} with the check-out form")
    public void iCheckOutWithForm(String plate) {
        page.checkOut(plate);
    }

    /** Blocks a spot from the spots table, like an attendant closing it off. */
    @When("I mark spot {string} as occupied by hand")
    public void iMarkSpotOccupied(String spotId) {
        page.markSpotOccupied(spotId);
    }

    /** value: "" (all), "AVAILABLE" or "OCCUPIED". */
    @When("I filter the spots by {string}")
    public void iFilterSpots(String value) {
        page.filterSpots(value);
    }

    @When("I add a floor named {string}")
    public void iAddFloor(String name) {
        page.addFloor(name);
    }

    @When("I reset the garage and confirm")
    public void iResetAndConfirm() {
        page.resetGarage(true);
    }

    @When("I reset the garage and cancel")
    public void iResetAndCancel() {
        page.resetGarage(false);
    }

    // ---------------- Then

    /** Waits for the banner text, then checks it is styled as a success (green) message. */
    @Then("I see the success message {string}")
    public void iSeeSuccessMessage(String text) {
        page.waitForMessage(text);
        assertThat(page.messageIsSuccess()).as("message is a success message").isTrue();
    }

    /** Waits for the banner text, then checks it is styled as an error (red) message. */
    @Then("I see the error message {string}")
    public void iSeeErrorMessage(String text) {
        page.waitForMessage(text);
        assertThat(page.messageIsError()).as("message is an error message").isTrue();
    }

    /** Waits until the summary counters reach these numbers. */
    @Then("the page shows {int} available and {int} occupied spots")
    public void pageShowsCounts(int available, int occupied) {
        page.waitForCounts(available, occupied);
    }

    @Then("the summary shows {int} spots in total")
    public void summaryShowsTotal(int total) {
        assertThat(page.totalSpots()).isEqualTo(total);
    }

    /** Rows currently in the spots table (the filter changes this). */
    @Then("the spots table lists {int} spots")
    public void spotsTableLists(int count) {
        page.waitForSpotRowCount(count);
    }

    @Then("spot {string} shows status {string}")
    public void spotShowsStatus(String spotId, String status) {
        page.waitForSpotStatus(spotId, status);
    }

    @Then("the visit history contains {string}")
    public void historyContains(String text) {
        page.waitForHistoryContaining(text);
    }

    /** The plate box keeps the typed plate after an error, and is empty after a success. */
    @Then("the plate box still contains {string}")
    public void plateBoxContains(String text) {
        assertThat(page.checkInPlateValue()).isEqualTo(text);
    }

    /** Waits for the floor name, then proves it is text: no real <b> element was created. */
    @Then("the floors list shows {string} as plain text")
    public void floorsListShowsPlainText(String text) {
        page.waitForFloorListContaining(text);
        assertThat(page.floorsTableHasElement("b")).as("HTML was rendered as an element").isFalse();
    }

    @Then("exactly {long} check-in request(s) was/were sent")
    public void checkInRequestsSent(long count) {
        assertThat(page.checkInRequestsSent()).isEqualTo(count);
    }

    /** Runs axe-core on the current page state. */
    @Then("the page has no accessibility violations")
    public void noAccessibilityViolations() {
        assertThat(page.accessibilityViolations()).as("accessibility violations").isEmpty();
    }
}
