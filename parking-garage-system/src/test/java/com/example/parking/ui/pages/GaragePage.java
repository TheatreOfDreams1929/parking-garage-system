package com.example.parking.ui.pages;

import com.deque.html.axecore.selenium.AxeBuilder;
import org.openqa.selenium.Alert;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.Keys;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.interactions.Actions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.Select;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.time.Duration;
import java.util.List;

/**
 * Page Object for the garage page. Tests say WHAT to do ("check in this car");
 * this class knows HOW (which element to click, what to wait for).
 *
 * Rules used here:
 *  - locators live in one place (the constants below), so a UI change is fixed once
 *  - every wait is on a real condition (text / element), never Thread.sleep
 *  - elements are looked up again on each use, because the page re-draws its tables
 */
public class GaragePage {

    // Locators: ids / data-attributes from the page's HTML (src/main/resources/static)
    // Summary counters and the message banner
    private static final By TOTAL_COUNT = By.id("total-count");
    private static final By AVAILABLE_COUNT = By.id("available-count");
    private static final By OCCUPIED_COUNT = By.id("occupied-count");
    private static final By MESSAGE = By.id("message");

    // Check-in and check-out forms
    private static final By CHECKIN_PLATE = By.id("checkin-plate");
    private static final By CHECKIN_SPOT = By.id("checkin-spot");
    private static final By CHECKIN_BUTTON = By.id("checkin-btn");
    private static final By CHECKOUT_PLATE = By.id("checkout-plate");
    private static final By CHECKOUT_BUTTON = By.id("checkout-btn");

    // Spots table (rows are re-drawn after every change), floors and history
    private static final By SPOT_FILTER = By.id("spot-filter");
    private static final By RESET_BUTTON = By.id("reset-btn");
    private static final By SPOT_ROWS = By.cssSelector("#spots-table tbody tr");
    private static final By FLOOR_NAME = By.id("floor-name");
    private static final By ADD_FLOOR_BUTTON = By.id("add-floor-btn");
    private static final By FLOORS_TABLE = By.id("floors-table");
    private static final By HISTORY_TABLE = By.id("history-table");

    private final WebDriver driver;
    private final WebDriverWait wait;   // explicit wait: polls a condition for up to 10 s
    private final String baseUrl;

    /** baseUrl is the running app, e.g. "http://localhost:8080" (no trailing slash). */
    public GaragePage(WebDriver driver, String baseUrl) {
        this.driver = driver;
        this.baseUrl = baseUrl;
        this.wait = new WebDriverWait(driver, Duration.ofSeconds(10));
    }

    // ------------------------------------------------------------ opening

    /** Opens the page and waits until the first data load has finished. */
    public GaragePage open() {
        driver.get(baseUrl + "/");
        // rows appear only after the page's JavaScript has fetched the spots from the API
        wait.until(ExpectedConditions.presenceOfElementLocated(SPOT_ROWS));
        return this;
    }

    // ------------------------------------------------------------ summary counters

    /** Total / available / occupied numbers shown in the summary at the top of the page. */
    public int totalSpots() {
        return number(TOTAL_COUNT);
    }

    public int availableSpots() {
        return number(AVAILABLE_COUNT);
    }

    public int occupiedSpots() {
        return number(OCCUPIED_COUNT);
    }

    /** Waits until both counters show these values (counters update after the API call returns). */
    public void waitForCounts(int available, int occupied) {
        wait.until(d -> availableSpots() == available && occupiedSpots() == occupied);
    }

    // ------------------------------------------------------------ check in / out

    /** Types the plate and clicks "Check in"; the car gets the first free spot. */
    public void checkIn(String plate) {
        type(CHECKIN_PLATE, plate);
        click(CHECKIN_BUTTON);
    }

    /** Types the plate and presses Enter instead of clicking the button. */
    public void checkInWithEnterKey(String plate) {
        type(CHECKIN_PLATE, plate);
        visible(CHECKIN_PLATE).sendKeys(Keys.ENTER);
    }

    /** Types the plate and double-clicks the check-in button, like an impatient user. */
    public void checkInWithDoubleClick(String plate) {
        type(CHECKIN_PLATE, plate);
        new Actions(driver).doubleClick(visible(CHECKIN_BUTTON)).perform();
    }

    /** How many check-in requests this page has sent to the server so far (read from the browser). */
    public long checkInRequestsSent() {
        // the browser's Performance API keeps a log of every network request the page made
        Object count = ((JavascriptExecutor) driver).executeScript(
                "return performance.getEntriesByType('resource').filter(r => r.name.includes('/api/cars/check-in')).length;");
        return (Long) count;
    }

    /** Types the plate, picks a specific spot in the drop-down and clicks "Check in". */
    public void checkInToSpot(String plate, String spotId) {
        type(CHECKIN_PLATE, plate);
        new Select(visible(CHECKIN_SPOT)).selectByValue(spotId);
        click(CHECKIN_BUTTON);
    }

    /** Types the plate in the check-out form and clicks "Check out". */
    public void checkOut(String plate) {
        type(CHECKOUT_PLATE, plate);
        click(CHECKOUT_BUTTON);
    }

    /** Uses the "Check out" button on the car's row in the parked-cars table. */
    public void checkOutFromTable(String plate) {
        click(By.cssSelector("#cars-table tr[data-plate='" + plate + "'] button"));
    }

    /** Current text in the check-in plate box (read from the "value" attribute, not getText). */
    public String checkInPlateValue() {
        return visible(CHECKIN_PLATE).getAttribute("value");
    }

    // ------------------------------------------------------------ message banner

    /** Waits for the banner to contain the text and returns the full banner text. */
    public String waitForMessage(String containing) {
        wait.until(ExpectedConditions.textToBePresentInElementLocated(MESSAGE, containing));
        return visible(MESSAGE).getText();
    }

    /** The banner's CSS class tells its kind: "error" (red) or "ok" (green). */
    public boolean messageIsError() {
        return "error".equals(visible(MESSAGE).getAttribute("class"));
    }

    public boolean messageIsSuccess() {
        return "ok".equals(visible(MESSAGE).getAttribute("class"));
    }

    // ------------------------------------------------------------ spots table

    /** Number of rows currently shown in the spots table (affected by the filter). */
    public int spotRowCount() {
        return driver.findElements(SPOT_ROWS).size();
    }

    public void waitForSpotRowCount(int expected) {
        wait.until(d -> spotRowCount() == expected);
    }

    /** value: "" (all), "AVAILABLE" or "OCCUPIED" */
    public void filterSpots(String value) {
        new Select(visible(SPOT_FILTER)).selectByValue(value);
    }

    /** Clicks the secondary button on the spot's row, which blocks the spot by hand. */
    public void markSpotOccupied(String spotId) {
        click(By.cssSelector("#spots-table tr[data-spot-id='" + spotId + "'] button.secondary"));
    }

    /** Clicks "Reset garage" and answers the "Are you sure?" dialog (accept = OK, otherwise Cancel). */
    public void resetGarage(boolean confirm) {
        click(RESET_BUTTON);
        // the confirm() dialog is a native browser alert, not part of the HTML
        Alert dialog = wait.until(ExpectedConditions.alertIsPresent());
        if (confirm) {
            dialog.accept();
        } else {
            dialog.dismiss();
        }
    }

    /** Waits until the spot's row shows the status text (e.g. "OCCUPIED"). */
    public void waitForSpotStatus(String spotId, String status) {
        By row = By.cssSelector("#spots-table tr[data-spot-id='" + spotId + "']");
        wait.until(ExpectedConditions.textToBePresentInElementLocated(row, status));
    }

    // ------------------------------------------------------------ parked cars and history

    /** Waits until the parked-cars table has a row for this plate showing this spot. */
    public void waitForParkedCar(String plate, String spotId) {
        By row = By.cssSelector("#cars-table tr[data-plate='" + plate + "']");
        wait.until(ExpectedConditions.textToBePresentInElementLocated(row, spotId));
    }

    /** Waits until the visit-history table contains the text (e.g. a plate that checked out). */
    public void waitForHistoryContaining(String text) {
        wait.until(ExpectedConditions.textToBePresentInElementLocated(HISTORY_TABLE, text));
    }

    // ------------------------------------------------------------ floors

    /** Types a floor name and clicks "Add floor". */
    public void addFloor(String name) {
        type(FLOOR_NAME, name);
        click(ADD_FLOOR_BUTTON);
    }

    /** Waits until the floors table shows the text. */
    public void waitForFloorListContaining(String text) {
        wait.until(ExpectedConditions.textToBePresentInElementLocated(FLOORS_TABLE, text));
    }

    /** True if the floors table contains a real HTML element of this tag (e.g. "b") - used to prove text is not rendered as HTML. */
    public boolean floorsTableHasElement(String tagName) {
        return !driver.findElements(By.cssSelector("#floors-table " + tagName)).isEmpty();
    }

    // ------------------------------------------------------------ accessibility

    /** Runs axe-core on the page as it is now; returns one readable line per violated rule (empty = fine). */
    public List<String> accessibilityViolations() {
        return new AxeBuilder().analyze(driver).getViolations().stream()
                .map(v -> v.getId() + " (" + v.getImpact() + ", " + v.getNodes().size() + " elements)")
                .toList();
    }

    // ------------------------------------------------------------ small helpers

    /** Finds the element fresh and waits until it is displayed (avoids stale references). */
    private WebElement visible(By locator) {
        return wait.until(ExpectedConditions.visibilityOfElementLocated(locator));
    }

    /** Waits until the element is visible and enabled, then clicks it. */
    private void click(By locator) {
        wait.until(ExpectedConditions.elementToBeClickable(locator)).click();
    }

    /** Replaces whatever is in the input with the given text. */
    private void type(By locator, String text) {
        WebElement input = visible(locator);
        input.clear();   // start from an empty box so old text is not appended to
        input.sendKeys(text);
    }

    /** Reads an element's text as an int (used for the counters). */
    private int number(By locator) {
        return Integer.parseInt(visible(locator).getText().trim());
    }
}
