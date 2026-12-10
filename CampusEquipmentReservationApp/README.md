# Campus Equipment Checkout · Refactored version

A desktop monolith for reserving campus equipment and recording pickup and return. The app, Swing interface, build tool, and test suite are written in Java. The JAR uses only the JDK’s standard libraries.

## Run the app

With Java 17 or newer, open a terminal in this folder and run the packaged app.

```powershell
java -jar build/campus-checkout.jar
```

| Role | Username | Password |
|---|---|---|
| Student | `alex` | `alex-demo` |
| Student | `jordan` | `jordan-demo` |
| Staff | `casey` | `casey-demo` |

The app uses fixed demo accounts and a local inventory catalog. Reservations and staff activity are saved in `data/campus-checkout.bin` under your current folder. You can supply a separate file for a demo with `java -jar build/campus-checkout.jar --data data/demo.bin`. The refactored version can also read a data file saved by the first Java version. Dates entered in Swing use the computer’s local timezone.

## Build and test

Use JDK 17 or newer. Both commands build `build/campus-checkout.jar`, and the second also runs the tests.

```powershell
java Build.java
java Build.java test
```

The unit tests exercise interval boundaries, validation, loan policies, kit composition, and state transitions. The acceptance tests exercise the real Swing panels and their button actions, prove that two Java processes competing for one slot save exactly one reservation, and verify that handoff history survives reopening the data file. Tests use temporary data, so they can run while your demo reservations remain saved separately.

## Demo workflow

1. Sign in as Alex. Enter a pickup time a minute or two in the future and a return time an hour later. Choose **Check availability**, select **Camera 12**, and choose **Reserve selected**.
2. Sign out and sign in as Jordan. Check the same window. Camera 12 and its kit show a conflict. Camera 13 remains available. Change the pickup to exactly Alex’s return time to see that back-to-back reservations are allowed.
3. Sign in as Casey. When Alex’s reservation begins, select it and choose **Check out selected**. Then choose **Check in selected**. The desk shows the status, actual handoff times, and staff member.

## Architecture and design patterns

Swing sends command objects to the application services in the same JVM. The reservation store uses a file lock around each read, conflict check, and save. A completed write replaces the old snapshot atomically on the local filesystem. A kit booking saves every physical item ID together. Checkout also checks the physical items against active loans, so a late return can block a scheduled pickup until the equipment is checked in.

| Pattern | Implementation | Purpose |
|---|---|---|
| State | `ReservationState` in `Domain.java` | The enum’s state-specific methods decide whether cancel, checkout, and return are allowed. |
| Strategy | `LoanPolicy`, `MaximumHours`, and `SameDayLaptopLoan` in `Domain.java` | Equipment delegates duration validation to its configured policy. |
| Command | [`CheckoutCommand.java`](src/campus/CheckoutCommand.java) | Swing buttons create commands carrying the actor and action inputs. |
| Chain of Responsibility | `BookingCheck`, `ValidTimeWindow`, `ValidDuration`, and `AvailableItems` in [`ReservationService.java`](src/campus/ReservationService.java) | Checks run in order and stop on the first invalid rule or conflict. |
| Observer | `HandoffEvents` and `HandoffListener` in [`CheckoutFacade.java`](src/campus/CheckoutFacade.java), plus `HandoffEvent` in `Domain.java` | A listener adds the audit entry to the snapshot in the same write as the state change. |
| Facade | [`CheckoutFacade.java`](src/campus/CheckoutFacade.java) | Coordinates authorization, physical inventory checks, state changes, and audit events for checkout and return. |
| Composite | `Equipment`, `EquipmentItem`, and `EquipmentKit` in `Domain.java` | An item and a kit both provide the physical inventory IDs used in conflict checks. |

The [updated UML](UML.md) includes use cases, a class diagram, sequences for reservations and staff handoffs, and the reservation lifecycle.

## Refactoring notes for the final project

| Area | First Java version | Refactored Java version | Why it matters |
|---|---|---|---|
| Swing responsibilities | `CheckoutPanel` built login, student booking, staff handoffs, and all shared tables. | [`CheckoutPanel`](src/campus/CheckoutPanel.java) manages sign-in and screen switching. [`StudentPanel`](src/campus/StudentPanel.java) and [`StaffPanel`](src/campus/StaffPanel.java) own their workflows. [`SwingViews`](src/campus/SwingViews.java) holds shared table and form code. | A change to the booking form can be made in `StudentPanel`. A change to how both screens display a table can be made in `SwingViews`. |
| Application boundaries | `CheckoutApplication.java` contained the command types, booking checks, event publisher, and checkout facade. | Commands, reservations, and checkout each have a source file. `CheckoutApplication` wires those parts together and serves the Swing screens. | The implementation of each pattern is easier to find. Booking and handoff rules have separate places to change and review. |
| Availability | `AvailableItems` scanned saved reservations once per piece of equipment or kit shown on the dashboard. | `ReservationStore.Snapshot.bookedItemIds()` computes the set of blocked physical items once per availability request. `AvailableItems` checks each item or kit against that set. Saving a booking computes a fresh set within the locked write. | A preview does one reservation scan for the selected window. A concurrent booking is still rejected even if two students saw the same slot as available. |
| Staff desk | The reservation table loaded status first, then queried storage again whenever the staff member selected a row. | `CheckoutApplication.desk()` loads status and handoff history together. `StaffPanel` reads the selected row’s history from that loaded snapshot. | Selecting a row requires no disk read. Status and audit history come from the same point in time, and **Refresh reservations** updates both. Staff handoffs refresh the desk after saving. |

### Trace a request in the video

Show Alex reserving Camera 12 and Jordan trying an overlapping booking. Start at **Reserve selected** in `StudentPanel`. The button creates `ReserveEquipmentCommand`, which calls `CheckoutApplication.reserve()`. `ReservationService.reserve()` takes the file lock through `ReservationStore.write()`, builds the current set of booked physical items, and runs the Chain of Responsibility for the time window, loan duration, and item availability. A valid booking is saved before Swing shows confirmation. An overlap raises `RuleViolation`, and Swing displays the reason without saving a second reservation.

For the staff portion, follow `CheckOutEquipmentCommand` or `CheckInEquipmentCommand` to `CheckoutFacade`. `ReservationState` determines whether the handoff is legal. `HandoffEvents` notifies the audit listener, so the status and audit entry are saved together. `StaffPanel` reloads the desk after the save and shows the updated row and history.

### Verification

Ran the same 11 scenarios against both versions. Each version passed six unit tests and five acceptance tests, including overlapping and back-to-back bookings, two processes competing for one slot, kit conflicts, checkout, late return, and audit persistence. A separate compatibility check wrote a reservation with the first version, checked it out and returned it with the refactored version, and read the result back with the first version.
