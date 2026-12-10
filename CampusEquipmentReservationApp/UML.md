# Campus Equipment Checkout UML · Refactored version

These diagrams describe the Java Swing implementation. The interface, services, and local file storage are packaged in one JAR.

## Use cases

```mermaid
flowchart LR
    Student["«actor» Student"]
    Staff["«actor» Staff"]
    subgraph App["Campus Equipment Checkout"]
        Browse([Browse equipment and check availability])
        Reserve([Reserve an item or kit])
        View([View own reservations])
        Cancel([Cancel own reservation])
        Find([Find a reservation])
        Checkout([Check out equipment])
        Return([Check in equipment])
        Audit([View handoff history])
    end
    Student --- Browse
    Student --- Reserve
    Student --- View
    Student --- Cancel
    Staff --- Find
    Staff --- Checkout
    Staff --- Return
    Staff --- Audit
```

## Core class diagram

```mermaid
classDiagram
    class CheckoutPanel
    class StudentPanel
    class StaffPanel
    class SwingViews
    class CheckoutApplication
    class DeskSnapshot {
        +reservations()
        +handoffsFor(long reservationId)
    }
    class CheckoutCommand {
        <<interface>>
        +execute(CheckoutApplication app)
    }
    class ReserveEquipmentCommand
    class CancelReservationCommand
    class CheckOutEquipmentCommand
    class CheckInEquipmentCommand
    class ReservationService {
        +reserve(User student, Equipment equipment, TimeWindow window) long
        +cancel(User student, long id)
    }
    class CheckoutFacade {
        +checkOut(User staff, long id)
        +checkIn(User staff, long id)
    }
    class ReservationStore {
        +read(action)
        +write(action)
    }
    class Reservation {
        +long id
        +List~String~ itemIds
        +TimeWindow window
        +ReservationState state
    }
    class ReservationState {
        <<enumeration>>
        CONFIRMED
        CHECKED_OUT
        RETURNED
        CANCELLED
    }
    class Equipment {
        <<interface>>
        +physicalItems() List~EquipmentItem~
    }
    class EquipmentItem
    class EquipmentKit
    class LoanPolicy {
        <<interface>>
        +validate(TimeWindow window, String equipmentName, ZoneId campusZone)
    }
    class MaximumHours
    class SameDayLaptopLoan
    class BookingCheck {
        <<abstract>>
        +validate(BookingRequest request)
    }
    class BookingRequest {
        +bookedItemIds()
    }
    class ValidTimeWindow
    class ValidDuration
    class AvailableItems
    class HandoffEvents
    class HandoffListener {
        <<interface>>
        +onHandoff(event, snapshot)
    }
    CheckoutPanel --> CheckoutApplication
    CheckoutPanel --> StudentPanel : displays
    CheckoutPanel --> StaffPanel : displays
    StudentPanel ..> CheckoutCommand : creates
    StaffPanel ..> CheckoutCommand : creates
    StudentPanel ..> SwingViews : shared controls
    StaffPanel ..> SwingViews : shared controls
    StaffPanel --> DeskSnapshot : displays
    CheckoutApplication ..> DeskSnapshot : loads
    CheckoutCommand ..> CheckoutApplication : executes on
    CheckoutCommand <|.. ReserveEquipmentCommand
    CheckoutCommand <|.. CancelReservationCommand
    CheckoutCommand <|.. CheckOutEquipmentCommand
    CheckoutCommand <|.. CheckInEquipmentCommand
    CheckoutApplication --> ReservationService
    CheckoutApplication --> CheckoutFacade
    CheckoutApplication --> Equipment : catalog
    ReservationService --> ReservationStore
    ReservationService --> BookingCheck
    BookingCheck --> BookingCheck : next
    BookingCheck ..> BookingRequest : validates
    BookingCheck <|-- ValidTimeWindow
    BookingCheck <|-- ValidDuration
    BookingCheck <|-- AvailableItems
    Equipment <|.. EquipmentItem
    Equipment <|.. EquipmentKit
    EquipmentKit "1" o-- "1..*" Equipment : components
    EquipmentItem --> LoanPolicy
    LoanPolicy <|.. MaximumHours
    LoanPolicy <|.. SameDayLaptopLoan
    CheckoutFacade --> ReservationStore
    CheckoutFacade --> HandoffEvents
    HandoffEvents "1" o-- "0..*" HandoffListener
    ReservationStore ..> Reservation : persists in snapshot
    Reservation --> ReservationState
```

## Reserve equipment

```mermaid
sequenceDiagram
    actor Student
    participant Swing as StudentPanel
    participant Command as ReserveEquipmentCommand
    participant App as CheckoutApplication
    participant Service as ReservationService
    participant Store as ReservationStore
    participant Rules as BookingCheck chain

    Student->>Swing: Select equipment and enter dates
    Student->>Swing: Click Reserve selected
    Swing->>Command: execute(app)
    Command->>App: reserve(student, equipmentId, window)
    App->>Service: reserve(student, equipment, window)
    Service->>Store: write(action)
    Note right of Store: Lock file and load latest snapshot
    Note right of Store: Collect the booked physical item IDs for this window
    Store->>Rules: Validate window, duration, and availability inside action
    alt Invalid booking or overlapping item
        Rules-->>Swing: RuleViolation reaches action handler
        Note right of Store: Release lock without replacing snapshot
        Swing-->>Student: Show rejection reason
    else Slot is available
        Rules-->>Store: All checks pass
        Note right of Store: Save reservation with all physical IDs and release lock
        Store-->>Service: Reservation ID
        Service-->>App: Reservation ID
        App-->>Command: Reservation ID
        Command-->>Swing: Reservation ID
        Swing-->>Student: Refresh tables and show confirmation
    end
```

## Check out or return equipment

```mermaid
sequenceDiagram
    actor Staff
    participant Swing as StaffPanel
    participant Command as Handoff command
    participant App as CheckoutApplication
    participant Facade as CheckoutFacade
    participant Store as ReservationStore
    participant State as ReservationState
    participant Events as HandoffEvents
    participant Listener as HandoffListener

    Staff->>Swing: Select reservation and check out or check in
    Swing->>Command: execute(app)
    Command->>App: checkOut(staff, id) or checkIn(staff, id)
    App->>Facade: Delegate handoff
    Facade->>Facade: Require staff role
    Facade->>Store: write(action)
    Note right of Store: Load current reservation under lock
    Store->>State: Evaluate proposed transition inside action
    alt Invalid transition, checkout outside window, or item still out
        Note right of Store: Discard the attempted change
        Store-->>Swing: RuleViolation reaches action handler
        Swing-->>Staff: Show rejection reason
    else Handoff allowed
        Store->>Events: Publish handoff inside action
        Events->>Listener: onHandoff(event, snapshot)
        Listener-->>Store: Audit entry added to staged snapshot
        Note right of Store: Save state and audit entry together
        Store-->>Facade: Save complete
        Facade-->>App: Handoff complete
        App-->>Command: Handoff complete
        Command-->>Swing: Handoff complete
        Swing->>App: desk(staff)
        App->>Store: Read reservations and handoffs together
        Store-->>App: Values from the same stored snapshot
        App-->>Swing: DeskSnapshot
        Swing-->>Staff: Show new status and handoff history
    end
```

## Reservation lifecycle

```mermaid
stateDiagram-v2
    [*] --> CONFIRMED: Successful reservation
    CONFIRMED --> CANCELLED: Student cancels own reservation
    CONFIRMED --> CHECKED_OUT: Staff checkout during window and items physically available
    CHECKED_OUT --> RETURNED: Staff checks equipment in
    CANCELLED --> [*]
    RETURNED --> [*]
```

The planned booking window controls reservations. The actual loan status separately controls physical checkout. Staff can check in equipment after the planned return time.
