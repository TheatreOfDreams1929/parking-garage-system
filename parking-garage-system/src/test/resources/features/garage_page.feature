# Browser scenarios for the garage web page. This is the only kind of Cucumber test in the project:
#   feature (this file) -> steps (ui/steps/UiSteps.java) -> page object (ui/pages/GaragePage.java)
# Needs Chrome, so a normal "mvn test" skips it; run with "mvn test -Pui-tests".
# Run a subset with a tag:  mvn test -Pui-tests -Dcucumber.filter.tags="@smoke"
Feature: Garage page in a real browser
  As a garage attendant
  I want to use the web page to check cars in and out
  So that I do not need to call the API by hand

  Background:
    Given the garage page is open with 20 free spots

  # ---------------- Main journey

  @smoke
  Scenario: Page shows the summary and all spots
    Then the summary shows 20 spots in total
    And the page shows 20 available and 0 occupied spots
    And the spots table lists 20 spots

  @smoke
  Scenario: Attendant checks a car in and out
    When I check in car "ka 01 ab 1234"
    Then I see the success message "KA01AB1234 checked in to spot F1-A-001"
    And the page shows 19 available and 1 occupied spots
    When I check out car "KA01AB1234" from the parked cars table
    Then I see the success message "checked out from spot F1-A-001"
    And the page shows 20 available and 0 occupied spots
    And the visit history contains "KA01AB1234"

  @smoke
  Scenario: Invalid plate shows an error and keeps what was typed
    When I check in car "@@"
    Then I see the error message "licensePlate must be 2-10 letters or digits"
    And the plate box still contains "@@"
    And the page shows 20 available and 0 occupied spots

  # ---------------- Plate rules

  Scenario: A number with more than 4 digits in a row is refused
    When I check in car "KA01NG860234"
    Then I see the error message "at most 4 digits in a row"
    And the page shows 20 available and 0 occupied spots

  Scenario: A 4-digit number and 10 characters is accepted
    When I check in car "KA01NG8602"
    Then I see the success message "KA01NG8602 checked in to spot F1-A-001"

  Scenario: Same car cannot be checked in twice, even typed differently
    Given car "KA01AB1234" is checked in through the page
    When I check in car "KA-01-AB-1234"
    Then I see the error message "already parked in spot F1-A-001"
    And the page shows 19 available and 1 occupied spots

  # ---------------- Check in / out variations

  Scenario: Car is checked in to a chosen spot
    When I check in car "CAR1" to spot "F2-B-005"
    Then I see the success message "checked in to spot F2-B-005"
    And spot "F2-B-005" shows status "OCCUPIED"

  Scenario: Checking out a car that is not parked shows an error
    When I check out car "GHOST1" with the check-out form
    Then I see the error message "GHOST1 is not parked"

  # ---------------- Spots table

  Scenario: The available filter hides occupied spots
    Given car "CAR1" is checked in through the page
    When I filter the spots by "AVAILABLE"
    Then the spots table lists 19 spots

  Scenario: A spot blocked by hand is not offered to cars
    When I mark spot "F1-A-001" as occupied by hand
    Then I see the success message "Spot F1-A-001 marked OCCUPIED"
    And spot "F1-A-001" shows status "OCCUPIED"
    When I check in car "CAR1"
    Then I see the success message "CAR1 checked in to spot F1-A-002"

  # ---------------- Security

  Scenario: HTML typed into a name is shown as text, not rendered
    When I add a floor named "<b>Roof</b>"
    Then the floors list shows "<b>Roof</b>" as plain text

  # ---------------- Reset

  Scenario: Reset frees every spot and keeps the history
    Given car "CAR1" is checked in through the page
    And I mark spot "F2-B-005" as occupied by hand
    And the page shows 18 available and 2 occupied spots
    When I reset the garage and confirm
    Then I see the success message "Garage reset: 1 car(s) checked out, 1 spot(s) freed"
    And the page shows 20 available and 0 occupied spots
    And the visit history contains "CAR1"

  Scenario: Cancelling the reset changes nothing
    Given car "CAR1" is checked in through the page
    When I reset the garage and cancel
    Then the page shows 19 available and 1 occupied spots

  # ---------------- Defects found in exploratory testing (kept as regression checks)

  # DEF-10
  Scenario: Pressing Enter submits the check-in form
    When I type "ENTER1" in the plate box and press Enter
    Then I see the success message "ENTER1 checked in to spot F1-A-001"
    And the plate box still contains ""

  # DEF-9
  Scenario: Double-clicking Check in sends only one request
    When I double-click Check in for car "DBL1"
    Then I see the success message "DBL1 checked in to spot F1-A-001"
    And exactly 1 check-in request was sent

  # ---------------- Accessibility (axe-core), scanned in three page states

  @accessibility
  Scenario: Fresh page has no accessibility violations
    Then the page has no accessibility violations

  @accessibility
  Scenario: Page with a parked car has no accessibility violations
    Given car "AXE1" is checked in through the page
    Then the page has no accessibility violations

  @accessibility
  Scenario: Page showing an error has no accessibility violations
    When I check in car "@@"
    And I see the error message "letters or digits"
    Then the page has no accessibility violations
