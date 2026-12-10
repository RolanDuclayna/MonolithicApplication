package campus;

import java.awt.*;
import java.time.*;
import java.time.format.*;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;

final class SwingViews {
    private SwingViews() {}

    static final DateTimeFormatter DATE_INPUT = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm")
        .withResolverStyle(ResolverStyle.STRICT);
    static final Color INK = new Color(21, 42, 38);
    static final Color ACCENT = new Color(23, 88, 72);
    static final Color PAPER = new Color(244, 246, 242);
    static final Color LINE = new Color(213, 223, 215);
    static final Color ERROR_TEXT = new Color(138, 48, 33);

    static TableRows<Reservation> reservationRows(CheckoutApplication app, boolean staff) {
        ZoneId zone = app.clock().getZone();
        List<Column<Reservation>> columns = new ArrayList<>();
        columns.add(new Column<>("Reservation", row -> "#" + row.id()));
        columns.add(new Column<>("Equipment", row -> app.equipment(row.equipmentId()).name()));
        if (staff) columns.add(new Column<>("Student", row -> app.userName(row.studentId())));
        columns.add(new Column<>("Pickup", row -> format(row.window().start(), zone)));
        columns.add(new Column<>("Return due", row -> format(row.window().end(), zone)));
        columns.add(new Column<>("Status", row -> row.state().label));
        return new TableRows<>(columns);
    }

    static JPanel section(String title, JTable table, JPanel controls, JLabel note) {
        JPanel panel = new JPanel(new BorderLayout(0, 5));
        panel.setOpaque(false);
        JPanel top = stack(PAPER);
        addLeft(top, heading(title, 22));
        if (controls != null) addLeft(top, controls);
        if (note != null) {
            note.setBorder(new EmptyBorder(3, 2, 4, 2));
            addLeft(top, note);
        }
        panel.add(top, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(table);
        scroll.setColumnHeaderView(table.getTableHeader());
        scroll.setBorder(BorderFactory.createLineBorder(LINE));
        scroll.getViewport().setBackground(Color.WHITE);
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    static JTable table(String name, TableRows<?> model, int... widths) {
        JTable table = new JTable(model);
        table.setName(name);
        table.getAccessibleContext().setAccessibleName(name);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(29);
        table.setIntercellSpacing(new Dimension(8, 0));
        table.setShowGrid(false);
        table.setFillsViewportHeight(true);
        table.setSelectionBackground(new Color(220, 238, 228));
        table.setSelectionForeground(INK);
        table.getTableHeader().setReorderingAllowed(false);
        for (int index = 0; index < widths.length; index++) table.getColumnModel().getColumn(index).setPreferredWidth(widths[index]);
        return table;
    }

    static JLabel heading(String text, int size) {
        JLabel label = new JLabel(text);
        label.setForeground(INK);
        label.setFont(label.getFont().deriveFont(Font.BOLD, size));
        return label;
    }

    static JPanel stack(Color background) {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBackground(background);
        return panel;
    }

    static void addLeft(JPanel panel, JComponent component) {
        component.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(component);
    }

    static JPanel actions(JComponent... components) {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 0));
        panel.setOpaque(false);
        for (JComponent component : components) panel.add(component);
        return panel;
    }

    static JPanel field(String title, JTextField field) {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        panel.setOpaque(false);
        JLabel label = new JLabel(title);
        label.setLabelFor(field);
        panel.add(label, BorderLayout.NORTH);
        panel.add(field);
        return panel;
    }

    static JTextField timeField(String name, LocalDateTime time) {
        JTextField field = new JTextField(DATE_INPUT.format(time), 17);
        field.setName(name);
        return field;
    }

    static String format(Instant time, ZoneId zone) { return DATE_INPUT.format(time.atZone(zone)); }

    static <T> T selected(JTable table, TableRows<T> model) {
        int row = table.getSelectedRow();
        return row == -1 ? null : model.at(table.convertRowIndexToModel(row));
    }

    static <T> T requiredSelection(JTable table, TableRows<T> model, String help) {
        T result = selected(table, model);
        if (result == null) throw new RuleViolation(help);
        return result;
    }

    static <T> void selectRow(JTable table, TableRows<T> model, Predicate<T> match) {
        for (int index = 0; index < model.getRowCount(); index++) {
            if (match.test(model.at(index))) {
                int row = table.convertRowIndexToView(index);
                table.setRowSelectionInterval(row, row);
                return;
            }
        }
    }

    record Column<T>(String name, Function<T, String> value) {}

    static final class TableRows<T> extends AbstractTableModel {
        private final List<Column<T>> columns;
        private List<T> rows = List.of();

        TableRows(List<Column<T>> columns) { this.columns = List.copyOf(columns); }

        void replace(List<T> updated) {
            rows = List.copyOf(updated);
            fireTableDataChanged();
        }

        T at(int row) { return rows.get(row); }
        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return columns.size(); }
        @Override public String getColumnName(int column) { return columns.get(column).name(); }
        @Override public Object getValueAt(int row, int column) { return columns.get(column).value().apply(at(row)); }
    }
}
