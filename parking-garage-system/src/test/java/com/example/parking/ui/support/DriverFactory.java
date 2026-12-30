package com.example.parking.ui.support;

import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.firefox.FirefoxDriver;
import org.openqa.selenium.firefox.FirefoxOptions;
import org.openqa.selenium.safari.SafariDriver;

/**
 * Creates and holds the browser. One driver per thread (ThreadLocal), so the same code
 * stays safe if tests are later run in parallel.
 *
 * Choose the browser on the command line:  -Dbrowser=chrome (default) | firefox | safari
 * Show the browser window:                 -Dheadless=false   (default is headless)
 */
public final class DriverFactory {

    private static final ThreadLocal<WebDriver> DRIVER = new ThreadLocal<>();

    private DriverFactory() {
    }

    /** Starts the browser chosen by -Dbrowser / -Dheadless and stores it for this thread. */
    public static WebDriver start() {
        String browser = System.getProperty("browser", "chrome").toLowerCase();
        boolean headless = Boolean.parseBoolean(System.getProperty("headless", "true"));

        WebDriver driver = switch (browser) {
            case "chrome" -> new ChromeDriver(chromeOptions(headless));
            case "firefox" -> new FirefoxDriver(firefoxOptions(headless));
            case "safari" -> new SafariDriver();
            default -> throw new IllegalArgumentException(
                    "Unsupported browser '" + browser + "'. Use chrome, firefox or safari");
        };
        DRIVER.set(driver);
        return driver;
    }

    /** The driver of the current thread, or null if none was started. */
    public static WebDriver get() {
        return DRIVER.get();
    }

    /** Closes this thread's browser (if any) and forgets it. */
    public static void quit() {
        WebDriver driver = DRIVER.get();
        if (driver != null) {
            driver.quit();
            DRIVER.remove();
        }
    }

    /** Chrome settings: optional headless mode, fixed window size, flags for CI containers. */
    private static ChromeOptions chromeOptions(boolean headless) {
        ChromeOptions options = new ChromeOptions();
        if (headless) {
            options.addArguments("--headless=new");
        }
        // --no-sandbox / --disable-dev-shm-usage avoid crashes in Docker/CI; fixed size = stable layout
        options.addArguments("--no-sandbox", "--disable-dev-shm-usage", "--window-size=1400,1000");
        return options;
    }

    /** Firefox settings: optional headless mode and the same fixed window size as Chrome. */
    private static FirefoxOptions firefoxOptions(boolean headless) {
        FirefoxOptions options = new FirefoxOptions();
        if (headless) {
            options.addArguments("-headless");
        }
        options.addArguments("--width=1400", "--height=1000");
        return options;
    }
}
