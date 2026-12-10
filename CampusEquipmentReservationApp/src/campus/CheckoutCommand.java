package campus;

// Command
interface CheckoutCommand<T> { T execute(CheckoutApplication app); }

record ReserveEquipmentCommand(User student, String equipmentId, TimeWindow window) implements CheckoutCommand<Long> {
    @Override public Long execute(CheckoutApplication app) { return app.reserve(student, equipmentId, window); }
}

record CancelReservationCommand(User student, long id) implements CheckoutCommand<Void> {
    @Override public Void execute(CheckoutApplication app) { app.cancel(student, id); return null; }
}

record CheckOutEquipmentCommand(User staff, long id) implements CheckoutCommand<Void> {
    @Override public Void execute(CheckoutApplication app) { app.checkOut(staff, id); return null; }
}

record CheckInEquipmentCommand(User staff, long id) implements CheckoutCommand<Void> {
    @Override public Void execute(CheckoutApplication app) { app.checkIn(staff, id); return null; }
}
