import java.awt.*;
import java.util.List;
import javax.swing.*;

/** Presentation only. Call on the event thread with a verified bridge name or null. */
final class ConflictPopup {
    enum Choice {
        BRIDGE("Use verified Vesper bridge"), RECOMMENDED("Auto-Fix (keep recommended)"),
        FIRST("Keep first"), SECOND("Keep second"), SEARCH("Auto-Fix (find compatible versions)"),
        BOTH_OFF("Disable both"), CANCEL("Cancel and review manually");

        final String label;
        Choice(String label) { this.label = label; }
    }

    record Mod(String name, Icon icon, String version, String origin, String description) {}

    static String clean(String text) { return text == null ? "" : text; }
    record Advice(Choice keep, String text) {}

    // Runner labels identify the sole mod under comparison, including its version.
    static Advice measured(List<BenchmarkAdvisor.Row> rows, String first, String second) {
        var groups = BenchmarkAdvisor.groups(rows);
        Advice result = null;
        for (var a : groups) {
            var s = a.setup();
            if (!s.label().equals(first) || a.needed()>0 || s.scene().isBlank() || s.backend().isBlank()
                    || s.path().isBlank() || s.preset().isBlank() || s.flags().isBlank() || s.tuning().isBlank()) continue;
            var match = new BenchmarkAdvisor.Setup(second,s.path(),s.preset(),s.tuning(),s.flags(),s.sodium(),s.scene(),s.backend());
            for (var b : groups) {
                if (!b.setup().equals(match) || b.needed()>0) continue;
                Choice keep = wins(a,b) ? Choice.FIRST : wins(b,a) ? Choice.SECOND : null;
                if (keep == null || result != null && keep != result.keep()) return null;
                result = new Advice(keep,"Measured on "+s.scene()+" - keep "+(keep==Choice.FIRST?first:second)
                        +"\n"+a.description()+"\n"+b.description());
            }
        }
        return result;
    }

    private static boolean wins(BenchmarkAdvisor.Group a, BenchmarkAdvisor.Group b) {
        return BenchmarkAdvisor.compare(b,a).wins() && a.low1() >= b.low1()
                && a.low01() >= b.low01() && a.low01()>0 && a.spread() <= b.spread();
    }

    private static JTextArea paragraph(String message, int columns) {
        var area = new JTextArea(message, 0, columns);
        area.setFont(Look.font(13,false));
        area.setEditable(false);
        area.setOpaque(false);
        area.setForeground(Vesper.INK);
        area.setWrapStyleWord(true);
        area.setLineWrap(true);
        return area;
    }

    private static JPanel card(String position, Mod mod) {
        var panel = new JPanel(new BorderLayout(10, 8));
        panel.setOpaque(false);
        var heading = new JLabel(position, mod.icon(), SwingConstants.LEADING);
        heading.setFont(Look.font(14,true));
        heading.setForeground(Vesper.PURPLE);
        panel.add(heading, BorderLayout.NORTH);
        panel.add(paragraph(clean(mod.name())+"  "+clean(mod.version())+"\n"+clean(mod.origin())+"\n\n"+clean(mod.description()), 25));
        return panel;
    }

    static Choice show(Component parent, Mod first, Mod second, String reason,
                       Advice recommendation, String tradeoffs,
                       String dependencies, String verifiedBridge) {
        if (!SwingUtilities.isEventDispatchThread()) throw new IllegalStateException("Expected Swing event thread");
        var dialog = new JDialog(parent == null ? null : SwingUtilities.getWindowAncestor(parent),
                "Vesper \u2022 Mod conflict", Dialog.ModalityType.APPLICATION_MODAL);
        var body = new JPanel(new BorderLayout(12, 16));
        body.setBackground(Vesper.BG);
        body.setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));
        var cards = new JPanel(new GridLayout(1, 2, 16, 0));
        cards.setOpaque(false);
        cards.add(card("First", first));
        cards.add(card("Second", second));
        body.add(cards, BorderLayout.NORTH);
        boolean bridge = verifiedBridge != null && !verifiedBridge.isBlank();
        body.add(paragraph(clean(reason)+"\n\n"+(bridge ? "Verified bridge \u2022 "+verifiedBridge+"\n\n" : "")
                +(recommendation == null ? "No matched benchmark recommendation." : recommendation.text())
                +"\n\n"+clean(tradeoffs)+"\n\nAffected dependencies \u2022 "+clean(dependencies), 54));
        var actions = new JPanel(new GridLayout(0, 2, 8, 8));
        actions.setOpaque(false);
        Choice[] answer = {Choice.CANCEL};
        for (Choice choice : Choice.values()) {
            if (choice == Choice.RECOMMENDED && recommendation == null) continue;
            if (!bridge && choice == Choice.BRIDGE) continue;
            var button = new JButton(choice.label);
            button.setFont(Look.font(13,true));
            button.addActionListener(event -> {
                answer[0] = choice == Choice.RECOMMENDED ? recommendation.keep() : choice;
                dialog.dispose();
            });
            actions.add(button);
        }
        body.add(actions, BorderLayout.SOUTH);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        var scroll = new JScrollPane(body);
        scroll.setBackground(Vesper.BG);
        scroll.getViewport().setBackground(Vesper.BG);
        scroll.setBorder(null);
        dialog.setContentPane(scroll);
        dialog.pack();
        Rectangle bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        dialog.setSize(Math.min(bounds.width, dialog.getWidth()+24), Math.min(bounds.height, dialog.getHeight()));
        dialog.setLocationRelativeTo(parent);
        dialog.setVisible(true);
        return answer[0];
    }
}
