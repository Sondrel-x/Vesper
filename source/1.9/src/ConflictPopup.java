import java.awt.*;
import javax.swing.*;

/** Presentation only. Call on the event thread with a verified bridge name or null. */
final class ConflictPopup {
    enum Choice {
        BRIDGE("Use verified Vesper bridge"), RECOMMENDED("Keep recommended"),
        FIRST("Keep first"), SECOND("Keep second"), SEARCH("Find compatible versions"),
        BOTH_OFF("Disable both"), CANCEL("Cancel and review manually");

        final String label;
        Choice(String label) { this.label = label; }
    }

    record Mod(String name, Icon icon, String version, String origin, String description) {}

    private static JTextArea paragraph(String message, int columns) {
        var area = new JTextArea(message, 0, columns);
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
        heading.setForeground(Vesper.PURPLE);
        panel.add(heading, BorderLayout.NORTH);
        panel.add(paragraph(mod.name()+"  "+mod.version()+"\n"+mod.origin()+"\n\n"+mod.description(), 25));
        return panel;
    }

    static Choice show(Component parent, Mod first, Mod second, String reason,
                       String recommendation, boolean measured, String tradeoffs,
                       String dependencies, String verifiedBridge) {
        var dialog = new JDialog(SwingUtilities.getWindowAncestor(parent),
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
        body.add(paragraph(reason+"\n\n"+(bridge ? "Verified bridge \u2022 "+verifiedBridge+"\n\n" : "")
                +(measured ? "Measured" : "Predicted")+" recommendation \u2022 "+recommendation
                +"\n\n"+tradeoffs+"\n\nAffected dependencies \u2022 "+dependencies, 54));
        var actions = new JPanel(new GridLayout(0, 2, 8, 8));
        actions.setOpaque(false);
        Choice[] answer = {Choice.CANCEL};
        for (Choice choice : Choice.values()) {
            if (!bridge && choice == Choice.BRIDGE) continue;
            var button = new JButton(choice.label);
            button.addActionListener(event -> {
                answer[0] = choice;
                dialog.dispose();
            });
            actions.add(button);
        }
        body.add(actions, BorderLayout.SOUTH);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setContentPane(new JScrollPane(body));
        dialog.pack();
        Rectangle bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        dialog.setSize(Math.min(bounds.width, dialog.getWidth()+24), Math.min(bounds.height, dialog.getHeight()));
        dialog.setLocationRelativeTo(parent);
        dialog.setVisible(true);
        return answer[0];
    }
}
