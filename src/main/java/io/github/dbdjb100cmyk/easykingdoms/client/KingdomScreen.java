package io.github.dbdjb100cmyk.easykingdoms.client;

import io.github.dbdjb100cmyk.easykingdoms.KingdomView;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * Shows the kingdom and lets the player manage it. It decides nothing itself:
 * every button sends a command, and the server checks whether it is allowed.
 */
public class KingdomScreen extends Screen {
    private static final String KEY = "screen.mcaeasykingdoms.";
    private static final int ROW = 22;

    // static, so a refresh keeps the current tab and page
    private static int tab = 0;
    private static int page = 0;
    private static int province = 0;

    private boolean confirmRebel; // a rebellion needs a second click

    private final KingdomView view;

    public KingdomScreen(KingdomView view) {
        super(Component.translatable(KEY + "title"));
        this.view = view;
    }

    /** Keeps the single player world running while the screen is open. */
    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        int left = width / 2 - 160;

        label(left, 8, 320, view.name.isEmpty() ? tr("no_kingdom") : tr("name", view.name));
        String[] tabs = {"towns", "members", "invite", "war", "relations"};
        for (int i = 0; i < tabs.length; i++) {
            int index = i;
            Button button = button(left + i * 60, 22, 58, tr("tab." + tabs[i]), () -> {
                tab = index;
                page = 0;
                rebuildWidgets();
            });
            button.active = tab != i;
        }
        button(left + 300, 22, 20, Component.literal("X"), this::onClose);

        int top = 48;
        if (view.invitedTo != null) {
            label(left, top, 236, tr(view.invitedAsRuler ? "invitation_ruler" : "invitation", view.invitedTo));
            button(left + 240, top, 80, tr("accept"), () -> run("accept"));
            top += ROW;
        }

        // Every row is a little "draw me at height y"
        List<IntConsumer> rows = new ArrayList<>();
        switch (tab) {
            case 0 -> view.towns.forEach(town -> rows.add(y -> townRow(town, left, y)));
            case 1 -> view.members.forEach(member -> rows.add(y -> memberRow(member, left, y)));
            case 2 -> view.candidates.forEach(candidate -> rows.add(y -> candidateRow(candidate, left, y)));
            case 4 -> {
                if (!view.provinces.isEmpty()) {
                    KingdomView.Province shown = view.provinces.get(province % view.provinces.size());
                    rows.add(y -> provinceRow(shown.name, left, y));
                    if (!shown.name.equals("kingdom")) rows.add(y -> secessionRow(shown, left, y));
                    shown.relations.forEach(relation -> rows.add(y -> relationRow(shown.name, relation, left, y)));
                }
            }
            default -> {
                if (view.waitingForWinner) rows.add(y -> label(left, y, 320, tr("waiting")));
                if (view.mustKeep) view.towns.forEach(town -> rows.add(y -> keepRow(town, left, y)));
                view.decisions.forEach(name -> rows.add(y -> decisionRow(name, left, y)));
                view.wars.forEach(war -> rows.add(y -> warRow(war, left, y)));
                view.rebellions.forEach(rebellion -> {
                    rows.add(y -> rebellionRow(rebellion, left, y));
                    rebellion.towns.forEach(town -> rows.add(y -> label(left + 10, y, 310,
                            town.hp > 0 ? tr("rebel_town", town.name, town.hp) : tr("rebel_town_fallen", town.name))));
                });
                if (view.canWar && view.targetName != null) {
                    view.towns.forEach(town -> rows.add(y -> attackRow(town, left, y)));
                }
            }
        }
        int perPage = Math.max(1, (height - top - 52) / ROW);
        int pages = Math.max(1, (rows.size() + perPage - 1) / perPage);
        page = Math.min(page, pages - 1);

        if (rows.isEmpty()) label(left, top, 320, tr("empty." + tab));
        for (int i = page * perPage; i < Math.min(rows.size(), (page + 1) * perPage); i++) {
            rows.get(i).accept(top + (i - page * perPage) * ROW);
        }

        int bottom = height - 48;
        if (pages > 1) {
            button(left, bottom, 20, Component.literal("<"), () -> turn(-1)).active = page > 0;
            button(left + 24, bottom, 20, Component.literal(">"), () -> turn(1)).active = page < pages - 1;
        }
        if (view.mustRebel) {
            button(left + 200, bottom, 120, tr("rebel"), () -> {
                if (confirmRebel) {
                    run("rebel");
                } else {
                    confirmRebel = true;
                    rebuildWidgets();
                }
            }).setMessage(tr(confirmRebel ? "rebel_confirm" : "rebel"));
        } else if (view.shared) {
            button(left + 240, bottom, 80, tr("leave"), () -> run("leave"));
        }

        if (view.ruler && tab == 1) {
            EditBox box = new EditBox(font, left, height - 24, 236, 20, tr("new_name"));
            box.setMaxLength(32);
            box.setValue(view.name);
            addRenderableWidget(box);
            button(left + 240, height - 24, 80, tr("rename"), () -> {
                if (!box.getValue().isBlank()) run("name " + box.getValue().strip());
            });
        }
    }

    private void townRow(KingdomView.Town town, int left, int y) {
        label(left, y, 192, tr(town.capital ? "town_capital" : "town", town.name, town.owner, town.population));
        button(left + 196, y, 40, tr("teleport"), () -> {
            run("tp " + town.key);
            onClose();
        });
        if (view.ruler && !town.capital) {
            button(left + 240, y, 80, tr("make_capital"), () -> run("capital " + town.key));
        }
    }

    private void memberRow(KingdomView.Member member, int left, int y) {
        Component title = tr(member.ruler ? "role.ruler" : "role.member");
        label(left, y, 110, tr("member", member.name, title));
        if (!view.ruler || member.ruler) return;
        // A check mark shows that the member currently holds the title
        button(left + 114, y, 80, titled("commander", member.commander), () -> run("commander " + member.name));
        button(left + 196, y, 66, titled("diplomat", member.diplomat), () -> run("diplomat " + member.name));
        button(left + 264, y, 56, tr("kick"), () -> run("kick " + member.name));
    }

    private void candidateRow(KingdomView.Candidate candidate, int left, int y) {
        label(left, y, 120, Component.literal(candidate.name));
        if (!view.ruler) return;
        if (!candidate.member) {
            button(left + 124, y, 90, tr("invite_member"), () -> run("invite " + candidate.name));
        }
        button(left + 218, y, 102, tr("invite_ruler"), () -> run("invitecoruler " + candidate.name));
    }

    private void provinceRow(String name, int left, int y) {
        Component shown = name.equals("kingdom") ? tr("whole_kingdom") : tr("province", name);
        button(left, y, 320, shown, () -> {
            province = (province + 1) % view.provinces.size();
            page = 0;
            rebuildWidgets();
        });
    }

    private void secessionRow(KingdomView.Province shown, int left, int y) {
        label(left, y, 156, tr("secession"));
        Button button = button(left + 160, y, 160, tr(shown.bound ? "secession_bound" : "secession_free"),
                () -> run("secession " + shown.name));
        button.active = shown.canSetSecession;
    }

    private void rebellionRow(KingdomView.RebellionInfo r, int left, int y) {
        label(left, y, 210, tr("rebellion", r.rebelName, r.capitalName, r.capitalHp, r.minutesLeft));
        boolean rebel = r.rebelName.equals(view.me);
        if (rebel || view.canPeace) {
            button(left + 214, y, 52, titled("peace", r.offer.equals("peace")), () -> run("peace " + r.target));
        }
        if (rebel || view.canTruce) {
            button(left + 268, y, 52, titled("truce", r.offer.equals("truce")), () -> run("truce " + r.target));
        }
    }

    private void relationRow(String provinceName, KingdomView.Relation relation, int left, int y) {
        label(left, y, 210, Component.literal(relation.name));
        // Clicking goes to the next one
        String next = switch (relation.status) {
            case "default" -> "friend";
            case "friend" -> "neutral";
            case "neutral" -> "enemy";
            default -> "default";
        };
        button(left + 214, y, 106, tr("status." + relation.status),
                () -> run("relation " + provinceName + " " + next + " " + relation.name));
    }

    private void keepRow(KingdomView.Town town, int left, int y) {
        label(left, y, 210, tr("keep_row", town.name, town.population));
        button(left + 214, y, 106, tr("keep"), () -> run("keep " + town.key));
    }

    private void decisionRow(String name, int left, int y) {
        label(left, y, 156, tr("decision", name));
        button(left + 160, y, 78, tr("allow"), () -> run("allow " + name));
        button(left + 242, y, 78, tr("deny"), () -> run("deny " + name));
    }

    private void warRow(KingdomView.WarInfo war, int left, int y) {
        label(left, y, 210, tr("war", war.sourceName, war.sourceHp, war.targetName, war.targetHp, war.minutesLeft));
        // A check mark: somebody has already offered it
        if (view.canPeace) button(left + 214, y, 52, titled("peace", war.offer.equals("peace")), () -> run("peace " + war.target));
        if (view.canTruce) button(left + 268, y, 52, titled("truce", war.offer.equals("truce")), () -> run("truce " + war.target));
    }

    private void attackRow(KingdomView.Town from, int left, int y) {
        label(left, y, 210, tr("attack_from", view.targetName, from.name));
        button(left + 214, y, 106, tr("declare"), () -> run("war " + from.key));
    }

    private Component titled(String title, boolean has) {
        Component name = tr("title." + title);
        return has ? Component.literal("✔ ").append(name) : name;
    }

    private void turn(int by) {
        page += by;
        rebuildWidgets();
    }

    private void run(String command) {
        if (minecraft.player != null) minecraft.player.connection.sendCommand("kingdom " + command);
    }

    private Button button(int x, int y, int w, Component text, Runnable action) {
        return addRenderableWidget(Button.builder(text, b -> action.run()).bounds(x, y, w, 20).build());
    }

    private void label(int x, int y, int w, Component text) {
        addRenderableWidget(new StringWidget(x, y, w, 20, text, font));
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable(KEY + key, args);
    }
}
