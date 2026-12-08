package com.mrgregles.bsp_teleport.client;

import com.mrgregles.bsp_teleport.admin.AdminAction;
import com.mrgregles.bsp_teleport.admin.AdminData;
import com.mrgregles.bsp_teleport.ClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * The admin panel, Map layout: the network drawn as nodes (this server gold, a down server red), a detail pane for the
 * selected server with its players, and SETTINGS and WARPS tabs. Anything that moves more than one player, and
 * deleting a warp, asks "are you sure" in a popup first. Moderators see everything and can press nothing.
 */
public class AdminScreen extends Screen {
    private static final int W = 300, H = 214, TAB_W = 46;
    private static final int TQ = BandClient.TQ, BG = BandClient.BG, SLOT = BandClient.SLOT, DIM = BandClient.DIM, MUTED = BandClient.MUTED,
            TEXT = BandClient.TEXT, VIO = BandClient.VIO, GOLD = BandClient.GOLD, BAD = BandClient.BAD, OK = BandClient.OK;

    private enum Tab { NETWORK, SETTINGS, WARPS, PORTALS, TOKENS }

    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    /** The popup: a question and what a Yes does. */
    private record Confirm(String question, Runnable yes) {
    }

    private AdminData data;
    private Tab tab = Tab.NETWORK;
    private String selectedServer;
    private boolean pickingTarget;
    /** PORTALS tab: the node map instead of the grouped list (D66), and the selected portal on it. */
    private boolean portalMap;
    private String selectedPortal = "";
    /** TOKENS tab (D89, pick then place): the token picked on the left, 0 for none. */
    private int pickedToken;
    /** TOKENS tab (D185): what the box under the picked token is typing. */
    private enum TokenEdit { HINT, RENT_PRICE, FULL_PRICE, LENGTH }

    private TokenEdit tokenEdit = TokenEdit.HINT;
    /** The currency picked while typing a price. */
    private boolean editPieces = true;
    /** WARPS tab: the warp whose rules are being edited (D86), or null for the list. */
    @Nullable
    private String accessWarp;
    private String warpRuleKind = "RANK";
    private boolean warpRuleConsume;
    /** WARPS tab: the warp whose cost is being typed in the bottom strip (B24), or null for the Set warp strip. */
    @Nullable
    private String costWarp;
    /** D163: the currency picked in the cost strip; a free warp starts on pieces. */
    private boolean costPieces = true;
    private int scroll;
    private int left, top;
    /** Everything is drawn this many times bigger than vanilla's GUI scale; mouse positions are divided by it. */
    private float scale = 1f;
    private final List<Hit> hits = new ArrayList<>();
    @Nullable
    private Confirm confirm;
    private EditBox nameBox, textBox;

    public AdminScreen(AdminData data) {
        super(Component.translatable("screen.bsp_teleport.admin.title"));
        this.data = data;
        this.selectedServer = data.server();
        if (data.singlePlayer()) {
            tab = Tab.SETTINGS; // D135: no NETWORK tab in single player
        }
    }

    public static void show(AdminData data) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof AdminScreen screen) {
            screen.update(data);
        } else {
            mc.setScreen(new AdminScreen(data));
        }
    }

    public void update(AdminData data) {
        this.data = data;
        if (data.singlePlayer() && tab == Tab.NETWORK) {
            tab = Tab.SETTINGS;
        }
        if (data.servers().stream().noneMatch(s -> s.name().equals(selectedServer))) {
            selectedServer = data.server();
        }
    }

    @Override
    protected void init() {
        scale = ClientConfig.screenScale(width, height, W, H);
        left = ((int) (width / scale) - W) / 2;
        top = ((int) (height / scale) - H) / 2;
        nameBox = new EditBox(font, left + 10, top + H - 40, 90, 14, Component.literal("name"));
        nameBox.setMaxLength(16);
        nameBox.setHint(Component.translatable("screen.bsp_teleport.band.name_hint"));
        addRenderableWidget(nameBox);
        textBox = new EditBox(font, left + 10, top + H - 40, 120, 14, Component.literal("value"));
        textBox.setMaxLength(16);
        textBox.setResponder(v -> textBox.setTextColor(0xE0E0E0)); // a length marked wrong turns back as the admin types
        addRenderableWidget(textBox);
        tokenEdit = TokenEdit.HINT;
        // A resize makes new boxes, so what was typed is gone: the cost strip closes with it.
        costWarp = null;
        refreshBoxes();
    }

    private void refreshBoxes() {
        nameBox.visible = (tab == Tab.WARPS || tab == Tab.TOKENS) && !data.readOnly() && costWarp == null;
        textBox.visible = (tab == Tab.SETTINGS || tab == Tab.TOKENS || (tab == Tab.WARPS && (accessWarp != null || costWarp != null))) && !data.readOnly();
        nameBox.setHint(Component.translatable(tab == Tab.TOKENS ? "screen.bsp_teleport.admin.region_id" : "screen.bsp_teleport.band.name_hint"));
        nameBox.setMaxLength(tab == Tab.TOKENS ? 64 : 16);
        boolean pricing = tab == Tab.TOKENS && (tokenEdit == TokenEdit.RENT_PRICE || tokenEdit == TokenEdit.FULL_PRICE);
        textBox.setMaxLength(pricing ? 10 : tab == Tab.TOKENS ? (tokenEdit == TokenEdit.LENGTH ? 12 : 64) : costWarp != null ? 9 : 16);
        textBox.setFilter(costWarp != null || pricing ? text -> text.chars().allMatch(Character::isDigit) : text -> true);
        textBox.setTextColor(0xE0E0E0);
    }

    /**
     * D185: the box under the picked token types a price or the rent length, selected so typing replaces it; HINT puts
     * it back to the hint.
     */
    private void editToken(TokenEdit what, AdminData.TokenRow t) {
        tokenEdit = what;
        refreshBoxes();
        switch (what) {
            case RENT_PRICE, FULL_PRICE -> {
                boolean full = what == TokenEdit.FULL_PRICE;
                editPieces = t.price().pieces(full);
                textBox.setValue(String.valueOf(t.price().price(full)));
            }
            case LENGTH -> textBox.setValue(com.mrgregles.bsp_teleport.access.TokenPrice.describeLength(t.hours()));
            default -> textBox.setValue("");
        }
        if (what != TokenEdit.HINT) {
            textBox.moveCursorToEnd();
            textBox.setHighlightPos(0);
            setFocused(textBox);
        } else {
            setFocused(null);
        }
    }

    /** SET (or Enter) under the picked token: the hint, a price, or the rent length. */
    private void saveTokenEdit(AdminData.TokenRow t) {
        int n = t.token();
        String typed = textBox.getValue().trim();
        switch (tokenEdit) {
            case HINT -> {
                send(AdminAction.TOKEN_HINT, n + ";" + typed);
                textBox.setValue("");
            }
            case RENT_PRICE, FULL_PRICE -> {
                boolean full = tokenEdit == TokenEdit.FULL_PRICE;
                long amount;
                try {
                    amount = typed.isEmpty() ? t.price().price(full) : Long.parseLong(typed);
                } catch (NumberFormatException e) {
                    amount = com.mrgregles.bsp_teleport.access.TokenPrice.MAX_PRICE;
                }
                amount = Math.min(amount, com.mrgregles.bsp_teleport.access.TokenPrice.MAX_PRICE);
                // Typing a price puts that tier on sale.
                send(AdminAction.TOKEN_PRICE, n + ";" + (full ? "full" : "rent") + ";true;" + amount + ";" + editPieces);
                editToken(TokenEdit.HINT, t);
            }
            case LENGTH -> {
                int hours = com.mrgregles.bsp_teleport.access.TokenPrice.parseLength(typed);
                if (hours < 0) {
                    textBox.setTextColor(BAD); // not a length: stays for the admin to fix
                    return;
                }
                send(AdminAction.TOKEN_HOURS, n + ";" + hours);
                editToken(TokenEdit.HINT, t);
            }
        }
    }

    /** B24: the cost key opens the bottom strip with the warp's cost selected, so typing replaces it. */
    private void openCost(AdminData.WarpRow w) {
        costWarp = w.name();
        costPieces = w.cost() <= 0 || w.pieces();
        refreshBoxes();
        textBox.setValue(String.valueOf(w.cost()));
        textBox.setHighlightPos(0);
        setFocused(textBox);
    }

    private void closeCost() {
        costWarp = null;
        textBox.setValue("");
        setFocused(null);
        refreshBoxes();
    }

    /** An empty box keeps the amount (the currency still changes); 0 makes the warp free. */
    private void saveCost() {
        send(AdminAction.WARP_COST, costWarp + ";" + textBox.getValue().trim() + ";" + (costPieces ? "pieces" : "coins"));
        closeCost();
    }

    /** A cost as the admin reads it on a key: {@code 250c}, {@code 50,000p}, or Free. */
    private static String costLabel(int cost, boolean pieces) {
        return cost <= 0 ? Component.translatable("screen.bsp_teleport.admin.free").getString()
                : pieces ? String.format(java.util.Locale.ROOT, "%,dp", cost) : cost + "c";
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void send(AdminAction action, String arg) {
        ClientNet.sendAdmin(action, arg);
    }

    private void go(AdminAction action, String arg) {
        send(action, arg);
        onClose();
    }

    @Nullable
    private AdminData.ServerRow selected() {
        return data.servers().stream().filter(s -> s.name().equals(selectedServer)).findFirst().orElse(null);
    }

    // Drawing

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderBackground(g);
        g.pose().pushPose();
        g.pose().scale(scale, scale, 1f);
        hits.clear();
        g.fill(left - 1, top - 1, left + W + 1, top + H + 1, VIO);
        g.fill(left, top, left + W, top + H, BG);
        g.drawString(font, title.getString().toUpperCase(), left + 10, top + 8, VIO, false);
        small(g, Component.translatable(data.readOnly() ? "screen.bsp_teleport.admin.readonly" : "screen.bsp_teleport.admin.help").getString(), left + 10, top + 19, data.readOnly() ? GOLD : MUTED);

        Tab[] tabs = Tab.values();
        for (int i = 0; i < tabs.length; i++) {
            int tx = left + W - 10 - (tabs.length - i) * (TAB_W + 2);
            boolean on = tabs[i] == tab;
            // D135: in single player the NETWORK tab is greyed and cannot be clicked.
            boolean off = tabs[i] == Tab.NETWORK && data.singlePlayer();
            g.fill(tx, top + 5, tx + TAB_W, top + 18, on ? VIO : DIM);
            g.fill(tx + 1, top + 6, tx + TAB_W - 1, top + 17, SLOT);
            String label = Component.translatable("screen.bsp_teleport.admin.tab." + tabs[i].name().toLowerCase()).getString().toUpperCase();
            small(g, label, tx + (TAB_W - (int) (font.width(label) * 0.75f)) / 2, top + 8, on ? VIO : off ? DIM : MUTED);
            if (off) {
                continue;
            }
            Tab t = tabs[i];
            hits.add(new Hit(tx, top + 5, TAB_W, 13, () -> {
                if (costWarp != null) {
                    closeCost();
                }
                tab = t;
                scroll = 0;
                pickingTarget = false;
                if (tokenEdit != TokenEdit.HINT) {
                    tokenEdit = TokenEdit.HINT;
                    textBox.setValue("");
                    setFocused(null);
                }
                refreshBoxes();
            }));
        }

        switch (tab) {
            case NETWORK -> drawNetwork(g);
            case SETTINGS -> drawSettings(g);
            case WARPS -> drawWarps(g);
            case PORTALS -> drawPortals(g);
            case TOKENS -> drawTokens(g);
        }
        drawFooter(g);
        super.render(g, (int) (mouseX / scale), (int) (mouseY / scale), partial);
        if (confirm != null) {
            drawConfirm(g);
        }
        g.pose().popPose();
    }

    private void drawNetwork(GuiGraphics g) {
        int sx = left + 10, sy = top + 28, sw = W - 20, sh = 92;
        g.fill(sx, sy, sx + sw, sy + sh, DIM);
        g.fill(sx + 1, sy + 1, sx + sw - 1, sy + sh - 1, SLOT);
        List<AdminData.ServerRow> servers = data.servers();
        int n = servers.size();
        int cx = sx + sw / 2, cy = sy + sh / 2;
        int[] nx = new int[n], ny = new int[n];
        for (int i = 0; i < n; i++) {
            double a = n == 1 ? 0 : -Math.PI / 2 + i * Math.PI * 2 / n;
            nx[i] = n == 1 ? cx : cx + (int) (Math.cos(a) * (sw / 2 - 48));
            ny[i] = n == 1 ? cy : cy + (int) (Math.sin(a) * (sh / 2 - 16));
        }
        // Lines from this server to the others.
        int hereIndex = 0;
        for (int i = 0; i < n; i++) {
            if (servers.get(i).here()) {
                hereIndex = i;
            }
        }
        for (int i = 0; i < n; i++) {
            if (i != hereIndex) {
                line(g, nx[hereIndex], ny[hereIndex], nx[i], ny[i], DIM);
            }
        }
        for (int i = 0; i < n; i++) {
            AdminData.ServerRow s = servers.get(i);
            boolean on = s.name().equals(selectedServer);
            int bw = Math.min(84, Math.max(64, (int) (font.width(s.name()) * 0.75f) + 12)), bh = 20; // audit: capped, the name is cut
            int bx = nx[i] - bw / 2, by = ny[i] - bh / 2;
            int border = s.here() ? GOLD : !s.up() ? BAD : TQ;
            g.fill(bx, by, bx + bw, by + bh, border);
            g.fill(bx + 1, by + 1, bx + bw - 1, by + bh - 1, on ? 0xFF0F2A28 : BG);
            small(g, clip(s.name(), bw - 8), bx + 4, by + 3, on ? TQ : TEXT);
            String count = s.up() ? Component.translatable("screen.bsp_teleport.admin.players", s.players().size()).getString()
                    : Component.translatable("screen.bsp_teleport.admin.restarting").getString();
            small(g, count, bx + 4, by + 11, s.up() ? MUTED : BAD);
            hits.add(new Hit(bx, by, bw, bh, () -> {
                selectedServer = s.name();
                pickingTarget = false;
                scroll = 0;
            }));
        }

        AdminData.ServerRow sel = selected();
        if (sel == null) {
            return;
        }
        int y = sy + sh + 6;
        g.fill(sx, y, sx + sw, y + 34, DIM);
        g.fill(sx + 1, y + 1, sx + sw - 1, y + 33, SLOT);
        g.drawString(font, sel.name(), sx + 4, y + 3, sel.here() ? GOLD : TEXT, false);
        // D70: whether this server needs access, written to the shared list.
        boolean needs = data.restricted().stream().anyMatch(r -> r.equalsIgnoreCase(sel.name()));
        String needsLabel = Component.translatable("screen.bsp_teleport.admin.needs_access").getString() + ": " + Component.translatable(needs ? "screen.bsp_teleport.admin.on" : "screen.bsp_teleport.admin.off").getString();
        button(g, sx + sw - 4, y + 20, needsLabel, needs ? GOLD : DIM, needs ? GOLD : MUTED, data.readOnly() ? null : () -> send(AdminAction.ACCESS_SERVER, sel.name() + ";" + !needs));
        if (!data.accessOn()) {
            small(g, Component.translatable("screen.bsp_teleport.admin.access_off").getString(), sx + 4, y + 24, MUTED);
        }
        String who = sel.players().isEmpty() ? Component.translatable("screen.bsp_teleport.admin.nobody").getString() : String.join(", ", sel.players());
        small(g, clip(who, Math.max(40, sw - 130)), sx + 4, y + 13, MUTED);
        if (!data.readOnly()) {
            int bx = sx + sw - 4;
            // B16: Send only when another server is up; its picker always has a way back.
            boolean anotherUp = data.servers().stream().anyMatch(o -> !o.name().equals(sel.name()) && o.up());
            if (pickingTarget) {
                bx = button(g, bx, y + 5, Component.translatable("screen.bsp_teleport.admin.cancel").getString(), DIM, MUTED, () -> pickingTarget = false) - 2;
                if (!anotherUp) {
                    String none = Component.translatable("screen.bsp_teleport.admin.no_other_server").getString();
                    small(g, none, bx - (int) (font.width(none) * 0.75f) - 4, y + 8, MUTED);
                }
                for (AdminData.ServerRow other : data.servers()) {
                    if (!other.name().equals(sel.name()) && other.up()) {
                        String label = Component.translatable("screen.bsp_teleport.admin.send_to", other.name()).getString();
                        if (bx - (int) (font.width(label.toUpperCase()) * 0.75f) - 8 < sx + 4 + (int) (font.width(sel.name())) + 4) {
                            break; // no room left on the row: the rest are reached with /bsptp send
                        }
                        bx = button(g, bx, y + 5, label, VIO, VIO, () -> ask(
                                Component.translatable("screen.bsp_teleport.admin.confirm_send", sel.players().size(), sel.name(), other.name()).getString(),
                                () -> go(AdminAction.SEND_ALL, sel.name() + ";" + other.name()))) - 2;
                    }
                }
            } else if (sel.here()) {
                if (anotherUp) {
                    bx = button(g, bx, y + 5, Component.translatable("screen.bsp_teleport.admin.send_all").getString(), VIO, VIO, () -> pickingTarget = true) - 2;
                }
                button(g, bx, y + 5, Component.translatable("screen.bsp_teleport.admin.bring_everyone").getString(), VIO, VIO, () -> ask(
                        Component.translatable("screen.bsp_teleport.admin.confirm_bring_all").getString(), () -> go(AdminAction.BRING_ALL, "*")));
            } else if (sel.up()) {
                bx = button(g, bx, y + 5, Component.translatable("screen.bsp_teleport.admin.go").getString(), TQ, TQ, () -> go(AdminAction.GO_SERVER, sel.name())) - 2;
                if (anotherUp) {
                    bx = button(g, bx, y + 5, Component.translatable("screen.bsp_teleport.admin.send_all").getString(), DIM, MUTED, () -> pickingTarget = true) - 2;
                }
                button(g, bx, y + 5, Component.translatable("screen.bsp_teleport.admin.bring_all").getString(), VIO, VIO, () -> ask(
                        Component.translatable("screen.bsp_teleport.admin.confirm_bring", sel.players().size(), sel.name()).getString(),
                        () -> go(AdminAction.BRING_ALL, sel.name())));
            }
        }
        // The selected server's players, scrollable.
        y += 38;
        int bottom = top + H - 24;
        int i = 0;
        for (String name : sel.players()) {
            if (i++ < scroll) {
                continue;
            }
            if (y + 16 > bottom) {
                break;
            }
            g.fill(sx, y, sx + sw, y + 14, DIM);
            g.fill(sx + 1, y + 1, sx + sw - 1, y + 13, SLOT);
            g.drawString(font, name, sx + 4, y + 3, TEXT, false);
            if (!data.readOnly()) {
                int bx = sx + sw - 4;
                bx = button(g, bx, y + 1, Component.translatable("screen.bsp_teleport.admin.last").getString(), DIM, MUTED, () -> go(AdminAction.GO_OFFLINE, name)) - 2;
                bx = button(g, bx, y + 1, Component.translatable("screen.bsp_teleport.admin.go_to").getString(), TQ, TQ, () -> go(AdminAction.GO_PLAYER, name)) - 2;
                button(g, bx, y + 1, Component.translatable("screen.bsp_teleport.admin.bring").getString(), VIO, VIO, () -> go(AdminAction.BRING_PLAYER, name));
            }
            y += 16;
        }
    }

    private void drawSettings(GuiGraphics g) {
        int y = top + 28;
        int bottom = top + H - 44;
        int i = 0;
        for (AdminData.Setting s : data.settings()) {
            if (i++ < scroll) {
                continue;
            }
            if (y + 16 > bottom) {
                break;
            }
            g.fill(left + 10, y, left + W - 10, y + 14, DIM);
            g.fill(left + 11, y + 1, left + W - 11, y + 13, SLOT);
            small(g, clip(Component.translatable("screen.bsp_teleport.admin.setting." + s.id()).getString(), W - 150), left + 14, y + 4, TEXT);
            int bx = left + W - 14;
            switch (s.kind()) {
                case "BOOL" -> {
                    boolean on = Boolean.parseBoolean(s.value());
                    button(g, bx, y + 1, Component.translatable(on ? "screen.bsp_teleport.admin.on" : "screen.bsp_teleport.admin.off").getString(), on ? OK : DIM, on ? OK : MUTED,
                            data.readOnly() ? null : () -> send(AdminAction.SET_SETTING, s.id() + ";" + !on));
                }
                case "INT" -> {
                    int v = parse(s.value());
                    bx = button(g, bx, y + 1, "+", DIM, TQ, data.readOnly() ? null : () -> send(AdminAction.SET_SETTING, s.id() + ";" + Math.min(s.max(), v + s.step()))) - 2;
                    String text = s.value();
                    int tw = (int) (font.width(text) * 0.75f) + 6;
                    small(g, text, bx - tw + 3, y + 4, GOLD);
                    bx -= tw + 2;
                    button(g, bx, y + 1, "-", DIM, TQ, data.readOnly() ? null : () -> send(AdminAction.SET_SETTING, s.id() + ";" + Math.max(s.min(), v - s.step())));
                }
                default -> {
                    small(g, clip(s.value().isEmpty() ? "-" : s.value(), 90), bx - 110, y + 4, GOLD);
                    if (!data.readOnly()) {
                        button(g, bx, y + 1, Component.translatable("screen.bsp_teleport.admin.set").getString(), GOLD, GOLD, () -> {
                            send(AdminAction.SET_SETTING, s.id() + ";" + textBox.getValue().trim());
                            textBox.setValue("");
                        });
                    }
                }
            }
            y += 16;
        }
        // Audit: placed in full here, since the warp-rules and TOKENS views move this box too.
        textBox.setX(left + 10);
        textBox.setWidth(120);
        textBox.setHint(Component.empty());
        textBox.setY(top + H - 42);
        if (!data.readOnly()) {
            small(g, Component.translatable("screen.bsp_teleport.admin.saved").getString(), left + 136, top + H - 38, MUTED);
            button(g, left + W - 10, top + H - 41, Component.translatable("screen.bsp_teleport.admin.reload").getString(), DIM, MUTED, () -> send(AdminAction.RELOAD, ""));
        }
    }

    private void drawWarps(GuiGraphics g) {
        if (accessWarp != null) {
            AdminData.WarpRow editing = data.warps().stream().filter(w -> w.name().equals(accessWarp)).findFirst().orElse(null);
            if (editing == null) {
                accessWarp = null;
                refreshBoxes();
            } else {
                drawWarpRules(g, editing);
                return;
            }
        }
        if (costWarp != null && data.warps().stream().noneMatch(w -> w.name().equals(costWarp))) {
            closeCost();
        }
        int y = top + 28;
        int bottom = top + H - 44;
        int i = 0;
        for (AdminData.WarpRow w : data.warps()) {
            if (i++ < scroll) {
                continue;
            }
            if (y + 18 > bottom) {
                break;
            }
            g.fill(left + 10, y, left + W - 10, y + 16, DIM);
            g.fill(left + 11, y + 1, left + W - 11, y + 15, SLOT);
            g.renderItem(com.mrgregles.bsp_teleport.util.Icons.stack(w.icon(), com.mrgregles.bsp_teleport.util.Icons.DEFAULT_WARP), left + 12, y);
            if (!data.readOnly()) {
                hits.add(new Hit(left + 11, y, 18, 16, () -> send(AdminAction.WARP_ICON, w.name())));
            }
            // B24: an admin reads the cost on its key; a moderator has no keys, so it stays in the details.
            String sub = (w.server().equals(data.server()) ? "" : w.server() + "  ") + (data.readOnly() && w.cost() > 0 ? costLabel(w.cost(), w.pieces()) + "  " : "")
                    + Component.translatable(w.restricted() ? "screen.bsp_teleport.admin.restricted" : "screen.bsp_teleport.admin.open").getString()
                    + (w.portal() ? "  " + Component.translatable("screen.bsp_teleport.admin.portal").getString() : "");
            int bx = left + W - 14;
            if (!data.readOnly()) {
                bx = button(g, bx, y + 2, Component.translatable("screen.bsp_teleport.admin.del").getString(), BAD, BAD, () -> ask(
                        Component.translatable("screen.bsp_teleport.admin.confirm_del", w.name()).getString(), () -> send(AdminAction.DEL_WARP, w.name()))) - 2;
                bx = button(g, bx, y + 2, Component.translatable("screen.bsp_teleport.admin.access_btn").getString(), w.rules().isEmpty() ? DIM : VIO, w.rules().isEmpty() ? MUTED : VIO, () -> {
                    if (costWarp != null) {
                        closeCost();
                    }
                    accessWarp = w.name();
                    scroll = 0;
                    refreshBoxes();
                }) - 2;
                bx = button(g, bx, y + 2, "P", w.portal() ? VIO : DIM, w.portal() ? VIO : MUTED, () -> send(AdminAction.WARP_PORTAL, w.name() + ";" + !w.portal())) - 2;
                bx = button(g, bx, y + 2, w.restricted() ? "R" : "O", w.restricted() ? VIO : DIM, w.restricted() ? VIO : MUTED, () -> send(AdminAction.WARP_RESTRICT, w.name() + ";" + !w.restricted())) - 2;
                bx = button(g, bx, y + 2, costLabel(w.cost(), w.pieces()), GOLD, GOLD, () -> openCost(w)) - 2;
                bx = button(g, bx, y + 2, Component.translatable("screen.bsp_teleport.admin.move_here").getString(), DIM, MUTED, () -> send(AdminAction.MOVE_WARP, w.name())) - 2;
            }
            int gx = button(g, bx, y + 2, Component.translatable("screen.bsp_teleport.admin.go").getString(), TQ, TQ, () -> go(AdminAction.GO_WARP, w.name()));
            // Audit: name and details on two small lines, cut to the room the keys leave.
            small(g, clip(w.name(), gx - (left + 30) - 4), left + 30, y + 2, TEXT);
            small(g, clip(sub, gx - (left + 30) - 4), left + 30, y + 9, w.portal() ? VIO : w.server().equals(data.server()) ? MUTED : VIO);
            y += 18;
        }
        if (costWarp != null) {
            int sy = top + H - 42;
            small(g, clip(Component.translatable("screen.bsp_teleport.admin.cost_of", costWarp).getString().toUpperCase(), 92), left + 10, sy + 4, GOLD);
            textBox.setX(left + 104);
            textBox.setY(sy);
            textBox.setWidth(44);
            textBox.setHint(Component.literal("0"));
            int sx = button(g, left + W - 10, sy + 1, Component.translatable("screen.bsp_teleport.admin.cancel").getString(), DIM, MUTED, this::closeCost) - 3;
            sx = button(g, sx, sy + 1, Component.translatable("screen.bsp_teleport.admin.save").getString(), TQ, TQ, this::saveCost);
            // D163: what players pay in, bank pieces or coins carried; the lit pill is the one saved.
            String pieces = Component.translatable("screen.bsp_teleport.admin.pieces").getString();
            String coins = Component.translatable("screen.bsp_teleport.admin.coins").getString();
            int px = left + 152 + keyWidth(pieces);
            button(g, px, sy + 1, pieces, costPieces ? TQ : DIM, costPieces ? TQ : MUTED, () -> costPieces = true);
            px += 3 + keyWidth(coins);
            button(g, px, sy + 1, coins, costPieces ? DIM : GOLD, costPieces ? MUTED : GOLD, () -> costPieces = false);
            int room = sx - (px + 4) - 4;
            if (room > 24) {
                small(g, clip(Component.translatable("screen.bsp_teleport.admin.cost_help").getString(), room), px + 4, sy + 4, MUTED);
            }
            return;
        }
        // Audit: placed in full here, since the warp-rules and TOKENS views move this box too.
        nameBox.setX(left + 10);
        nameBox.setWidth(90);
        nameBox.setHint(Component.translatable("screen.bsp_teleport.band.name_hint"));
        nameBox.setY(top + H - 42);
        if (!data.readOnly()) {
            button(g, left + W - 10, top + H - 41, Component.translatable("screen.bsp_teleport.admin.set_warp").getString(), GOLD, GOLD, () -> {
                send(AdminAction.SET_WARP, nameBox.getValue().trim() + ";0;false");
                nameBox.setValue("");
            });
        }
    }

    /** The rules of one warp (D86): the list with Del, then a row to add one. */
    private void drawWarpRules(GuiGraphics g, AdminData.WarpRow w) {
        int y = top + 28;
        small(g, Component.translatable("screen.bsp_teleport.admin.rules_of", w.name()).getString().toUpperCase(), left + 10, y, VIO);
        button(g, left + W - 10, y - 2, Component.translatable("screen.bsp_teleport.admin.back").getString(), DIM, MUTED, () -> {
            accessWarp = null;
            refreshBoxes();
        });
        y += 12;
        List<com.mrgregles.bsp_teleport.access.AccessRule> rules = com.mrgregles.bsp_teleport.access.AccessRule.parseList(w.rules());
        // B53 (D241): with LuckPerms' ranks, RANK shows the rank board in place of the text box; it takes room from the list.
        // Audit: capped so at least two rule rows stay in view, and the help line gives way to it.
        List<com.mrgregles.bsp_teleport.access.RankInfo> ranks = data.ranks();
        boolean board = !data.readOnly() && warpRuleKind.equals("RANK") && !ranks.isEmpty();
        int[] hidden = {0};
        int boardH = board ? RankBoard.draw(null, font, left + 12, 0, W - 24, 80, ranks, rules, new ArrayList<>(), hidden) : 0;
        if (!board) {
            small(g, Component.translatable("screen.bsp_teleport.portal.rules_help").getString(), left + 10, y, MUTED);
            y += 10;
        }
        int listEnd = top + H - 64 - (board ? boardH - 16 + (hidden[0] > 0 ? 16 : 0) + 2 : 0);
        if (rules.isEmpty()) {
            small(g, Component.translatable("screen.bsp_teleport.portal.rules_none").getString(), left + 12, y + 2, DIM);
            y += 14;
        }
        for (int i = 0; i < rules.size(); i++) {
            if (y + 14 > listEnd) {
                // Audit: more rules than fit above the add row; the rest are listed by /bsptp.
                small(g, "+" + (rules.size() - i), left + 14, y + 3, MUTED);
                y += 14;
                break;
            }
            g.fill(left + 10, y, left + W - 10, y + 12, DIM);
            g.fill(left + 11, y + 1, left + W - 11, y + 11, SLOT);
            com.mrgregles.bsp_teleport.access.OpenHours hours = rules.get(i).hours();
            if (hours != null) {
                // D150: the small day bar on a TIME rule's row (no now-mark: the panel does not carry the server's time).
                small(g, "time", left + 14, y + 3, TEXT);
                HoursBar.draw(g, left + 36, y + 3, 70, 6, hours, -1);
                small(g, clip(hours.describe(), W - 150), left + 112, y + 3, TEXT);
            } else {
                boolean unknown = RankBoard.unknown(rules.get(i), ranks);
                small(g, clip(RankBoard.describe(rules.get(i), ranks), unknown ? W - 150 : W - 70), left + 14, y + 3, TEXT);
            }
            int right = left + W - 12;
            if (!data.readOnly()) {
                int index = i;
                right = button(g, left + W - 14, y, Component.translatable("screen.bsp_teleport.admin.del").getString(), BAD, BAD, () -> send(AdminAction.WARP_RULE_DEL, w.name() + ";" + index)) - 2;
            }
            if (RankBoard.unknown(rules.get(i), ranks)) {
                RankBoard.unknownTag(g, font, right, y); // D244
            }
            y += 14;
        }
        if (data.readOnly()) {
            return;
        }
        y += 4;
        int px = left + 10;
        for (String kind : new String[]{"RANK", "ITEM", "NODE", "COINS", "PIECES", "TOKEN", "TIME"}) {
            boolean on = kind.equals(warpRuleKind);
            String label = Component.translatable("screen.bsp_teleport.portal.rule." + kind.toLowerCase()).getString();
            int pw = (int) (font.width(label.toUpperCase()) * 0.75f) + 8;
            g.fill(px, y, px + pw, y + 12, on ? VIO : DIM);
            g.fill(px + 1, y + 1, px + pw - 1, y + 11, SLOT);
            small(g, label.toUpperCase(), px + 4, y + 3, on ? VIO : MUTED);
            hits.add(new Hit(px, y, pw, 12, () -> warpRuleKind = kind));
            px += pw + 3;
        }
        y += 16;
        if (board) {
            List<RankBoard.Spot> spots = new ArrayList<>();
            RankBoard.draw(g, font, left + 12, y, W - 24, boardH, ranks, rules, spots, hidden);
            for (RankBoard.Spot spot : spots) {
                hits.add(new Hit(spot.x(), spot.y(), spot.w(), 12, () -> {
                    // Audit: removed by name, so a double click cannot take out the rule that moved into its place.
                    if (RankBoard.isUsed(rules, spot.rank())) {
                        send(AdminAction.WARP_RULE_DEL, w.name() + ";rank:" + spot.rank());
                    } else {
                        send(AdminAction.WARP_RULE_ADD, w.name() + ";RANK;" + spot.rank() + ";;false");
                    }
                }));
            }
            y += boardH + 4;
            textBox.visible = false;
            nameBox.visible = hidden[0] > 0;
            if (hidden[0] == 0) {
                return;
            }
            // More ranks than fit: the rest can still be typed (the server checks the name).
            small(g, Component.translatable("screen.bsp_teleport.rank.more", hidden[0]).getString(), left + 136, y + 3, MUTED);
            nameBox.setX(left + 12);
            nameBox.setY(y);
            nameBox.setWidth(120);
            nameBox.setHint(Component.translatable("screen.bsp_teleport.portal.rule_value"));
            button(g, left + W - 14, y + 1, Component.translatable("screen.bsp_teleport.portal.rule_add").getString(), TQ, TQ, () -> {
                send(AdminAction.WARP_RULE_ADD, w.name() + ";RANK;" + nameBox.getValue().trim() + ";;false");
                nameBox.setValue("");
            });
            return;
        }
        nameBox.setX(left + 12);
        nameBox.setY(y);
        nameBox.setWidth(120);
        nameBox.setHint(Component.translatable("screen.bsp_teleport.portal.rule_value"));
        textBox.setX(left + 136);
        textBox.setY(y);
        textBox.setWidth(36);
        textBox.setHint(Component.translatable("screen.bsp_teleport.portal.rule_count"));
        boolean time = warpRuleKind.equals("TIME");
        nameBox.visible = time || warpRuleKind.equals("RANK") || warpRuleKind.equals("NODE") || warpRuleKind.equals("ITEM");
        textBox.visible = time || warpRuleKind.equals("ITEM") || warpRuleKind.equals("COINS") || warpRuleKind.equals("PIECES");
        if (time) {
            // T82: from and to, one window per Add; a second window joins the warp's TIME rule (D158).
            nameBox.setWidth(44);
            nameBox.setHint(Component.translatable("screen.bsp_teleport.portal.time_hint"));
            small(g, Component.translatable("screen.bsp_teleport.portal.to").getString(), left + 60, y + 3, MUTED);
            textBox.setX(left + 74);
            textBox.setWidth(44);
            textBox.setHint(Component.translatable("screen.bsp_teleport.portal.time_hint"));
            small(g, clip(Component.translatable("screen.bsp_teleport.admin.rule_time_help").getString(), W - 170), left + 124, y + 3, MUTED);
        } else if (warpRuleKind.equals("ITEM")) {
            button(g, left + 230, y + 1, Component.translatable("screen.bsp_teleport.portal.rule_consume").getString(), warpRuleConsume ? OK : DIM, warpRuleConsume ? OK : MUTED, () -> warpRuleConsume = !warpRuleConsume);
        } else if (warpRuleKind.equals("TOKEN")) {
            small(g, Component.translatable("screen.bsp_teleport.admin.kind.warp").getString() + " " + w.name() + ": " + Component.translatable("screen.bsp_teleport.admin.tokens_list").getString().toLowerCase(), left + 12, y + 3, MUTED);
        }
        button(g, left + W - 14, y + 1, Component.translatable("screen.bsp_teleport.portal.rule_add").getString(), TQ, TQ, () -> {
            send(AdminAction.WARP_RULE_ADD, w.name() + ";" + warpRuleKind + ";" + (time ? nameBox.getValue().trim() + "-" + textBox.getValue().trim() : nameBox.getValue().trim())
                    + ";" + (time ? "" : textBox.getValue().trim()) + ";" + warpRuleConsume);
            nameBox.setValue("");
            textBox.setValue("");
        });
    }

    private void drawPortals(GuiGraphics g) {
        int y = top + 28;
        small(g, clip(Component.translatable("screen.bsp_teleport.admin.portals_help").getString(), W - 60), left + 10, y, MUTED);
        button(g, left + W - 10, y - 2, Component.translatable(portalMap ? "screen.bsp_teleport.admin.list" : "screen.bsp_teleport.admin.map").getString(), VIO, VIO, () -> {
            portalMap = !portalMap;
            scroll = 0;
        });
        y += 12;
        List<AdminData.PortalEntry> portals = data.portals();
        if (portals.isEmpty()) {
            small(g, Component.translatable("screen.bsp_teleport.admin.portals_none").getString(), left + 12, y + 4, MUTED);
            return;
        }
        int bottom = top + H - 24;
        if (portalMap) {
            int sx = left + 10, sw = W - 20, sh = 96;
            g.fill(sx, y, sx + sw, y + sh, DIM);
            g.fill(sx + 1, y + 1, sx + sw - 1, y + sh - 1, SLOT);
            int n = portals.size(), cx = sx + sw / 2, cy = y + sh / 2;
            int[] nx = new int[n], ny = new int[n];
            for (int i = 0; i < n; i++) {
                double a = -Math.PI / 2 + i * Math.PI * 2 / n;
                nx[i] = n == 1 ? cx : cx + (int) (Math.cos(a) * (sw / 2 - 52));
                ny[i] = n == 1 ? cy : cy + (int) (Math.sin(a) * (sh / 2 - 14));
            }
            for (int i = 0; i < n; i++) {
                for (int j = i + 1; j < n; j++) {
                    if (!portals.get(i).linkId().isEmpty() && portals.get(i).linkId().equals(portals.get(j).linkId())) {
                        line(g, nx[i], ny[i], nx[j], ny[j], VIO);
                    }
                }
                // D103: a one-way violet line to each Portal destination, with a dot at the far end.
                for (String target : portals.get(i).leadsTo()) {
                    for (int j = 0; j < n; j++) {
                        if (j != i && portals.get(j).id().equals(target)) {
                            line(g, nx[i], ny[i], nx[j], ny[j], VIO);
                            int ax = nx[i] + (nx[j] - nx[i]) * 4 / 5, ay = ny[i] + (ny[j] - ny[i]) * 4 / 5;
                            g.fill(ax - 2, ay - 2, ax + 2, ay + 2, VIO);
                        }
                    }
                }
            }
            if (selectedPortal.isEmpty() || portals.stream().noneMatch(p -> p.id().equals(selectedPortal))) {
                selectedPortal = portals.get(0).id();
            }
            for (int i = 0; i < n; i++) {
                AdminData.PortalEntry p = portals.get(i);
                boolean on = p.id().equals(selectedPortal);
                int bw = Math.min(80, Math.max(60, (int) (font.width(p.name()) * 0.75f) + 10)), bh = 18; // audit: capped, the name is cut
                int bx = nx[i] - bw / 2, by = ny[i] - bh / 2;
                int border = portalColour(p);
                g.fill(bx, by, bx + bw, by + bh, border);
                g.fill(bx + 1, by + 1, bx + bw - 1, by + bh - 1, on ? 0xFF0F2A28 : BG);
                small(g, clip(p.name(), bw - 6), bx + 3, by + 2, on ? TQ : TEXT);
                small(g, clip(p.server(), bw - 6), bx + 3, by + 10, p.server().equals(data.server()) ? GOLD : MUTED);
                hits.add(new Hit(bx, by, bw, bh, () -> selectedPortal = p.id()));
            }
            y += sh + 4;
            for (AdminData.PortalEntry p : portals) {
                if (p.id().equals(selectedPortal)) {
                    portalRow(g, y, p, true);
                }
            }
            return;
        }
        String lastServer = null;
        int i = 0;
        for (AdminData.PortalEntry p : portals) {
            if (!p.server().equals(lastServer)) {
                lastServer = p.server();
                if (i++ >= scroll) {
                    if (y + 10 > bottom) {
                        break;
                    }
                    small(g, p.server().toUpperCase() + (p.server().equals(data.server()) ? "  (" + Component.translatable("screen.bsp_teleport.admin.this_server").getString() + ")" : ""), left + 12, y, GOLD);
                    y += 10;
                }
            }
            if (i++ < scroll) {
                continue;
            }
            if (y + 18 > bottom) {
                break;
            }
            portalRow(g, y, p, false);
            y += 20;
        }
    }

    /** Turquoise for a lit portal, gold for one that is closed or waiting on a destination, red for a broken frame, a lock or a server that is down. */
    private int portalColour(AdminData.PortalEntry p) {
        return switch (p.status()) {
            case "READY" -> "open".equals(p.doors()) ? TQ : "locked".equals(p.doors()) ? BAD : GOLD;
            case "NO_DESTINATION", "WAITING", "MISSING", "LINK_IN_USE" -> GOLD;
            default -> BAD;
        };
    }

    private void portalRow(GuiGraphics g, int y, AdminData.PortalEntry p, boolean withServer) {
        g.fill(left + 10, y, left + W - 10, y + 18, DIM);
        g.fill(left + 11, y + 1, left + W - 11, y + 17, SLOT);
        small(g, clip(p.name(), 150), left + 14, y + 3, TEXT);
        String state = p.status().toLowerCase().replace('_', ' ') + (p.doors().isEmpty() ? "" : ", " + p.doors());
        small(g, clip((withServer ? p.server() + "  " : "") + p.x() + "," + p.y() + "," + p.z() + "  " + state + "  " + p.destination(), W - 150), left + 14, y + 11, portalColour(p));
        int bx = left + W - 14;
        if (!data.readOnly()) {
            boolean locked = "locked".equals(p.doors());
            bx = button(g, bx, y + 3, Component.translatable(locked ? "screen.bsp_teleport.admin.unlock" : "screen.bsp_teleport.admin.lock").getString(), locked ? BAD : DIM, locked ? BAD : MUTED,
                    () -> send(AdminAction.PORTAL_COMMAND, p.id() + ";" + (locked ? "unlock" : "lock"))) - 2;
            bx = button(g, bx, y + 3, Component.translatable("screen.bsp_teleport.admin.close_now").getString(), DIM, MUTED, () -> send(AdminAction.PORTAL_COMMAND, p.id() + ";close")) - 2;
            bx = button(g, bx, y + 3, Component.translatable("screen.bsp_teleport.admin.open_now").getString(), DIM, OK, () -> send(AdminAction.PORTAL_COMMAND, p.id() + ";open")) - 2;
        }
        button(g, bx, y + 3, Component.translatable("screen.bsp_teleport.admin.go").getString(), TQ, TQ, () -> go(AdminAction.GO_PORTAL, p.id()));
    }

    private record Target(String kind, String name) {
    }

    private List<Target> targets() {
        List<Target> out = new ArrayList<>();
        for (String s : data.restricted()) {
            out.add(new Target("server", s));
        }
        List<String> seen = new ArrayList<>();
        for (AdminData.PortalEntry p : data.portals()) {
            if (!seen.contains(p.name().toLowerCase())) {
                seen.add(p.name().toLowerCase());
                out.add(new Target("portal", p.name()));
            }
        }
        for (AdminData.WarpRow w : data.warps()) {
            out.add(new Target("warp", w.name()));
        }
        for (AdminData.TokenRow t : data.tokens()) {
            if ("region".equals(t.kind()) && out.stream().noneMatch(x -> x.kind().equals("region") && x.name().equalsIgnoreCase(t.target()))) {
                out.add(new Target("region", t.target()));
            }
        }
        return out;
    }

    @Nullable
    private AdminData.TokenRow tokenOf(String kind, String target) {
        for (AdminData.TokenRow t : data.tokens()) {
            if (t.kind().equals(kind) && t.target().equalsIgnoreCase(target)) {
                return t;
            }
        }
        return null;
    }

    private void drawTokens(GuiGraphics g) {
        int y = top + 28;
        small(g, clip(Component.translatable("screen.bsp_teleport.admin.tokens_help").getString(), W - 20), left + 10, y, MUTED);
        y += 12;
        // Left: the twenty tokens, seven across; dim means free, violet assigned, turquoise picked.
        int lx = left + 10;
        small(g, Component.translatable("screen.bsp_teleport.admin.tokens_list").getString().toUpperCase(), lx, y, MUTED);
        int gy = y + 10;
        for (AdminData.TokenRow t : data.tokens()) {
            int i = t.token() - 1;
            int cx = lx + (i % 7) * 19, cy = gy + (i / 7) * 19;
            boolean picked = t.token() == pickedToken, assigned = !t.kind().isEmpty();
            g.fill(cx, cy, cx + 18, cy + 18, picked ? TQ : assigned ? VIO : DIM);
            g.fill(cx + 1, cy + 1, cx + 17, cy + 17, picked ? 0xFF0F2A28 : SLOT);
            g.renderItem(new net.minecraft.world.item.ItemStack(com.mrgregles.bsp_teleport.registry.ModItems.ACCESS_TOKENS[i].get()), cx + 1, cy + 1);
            if (!assigned && !picked) {
                g.fill(cx + 1, cy + 1, cx + 17, cy + 17, 0x90000000);
            }
            int n = t.token();
            hits.add(new Hit(cx, cy, 18, 18, () -> {
                pickedToken = pickedToken == n ? 0 : n;
                if (tokenEdit != TokenEdit.HINT) {
                    tokenEdit = TokenEdit.HINT;
                    textBox.setValue("");
                    refreshBoxes();
                }
            }));
        }
        int infoY = gy + 3 * 19 + 2;
        AdminData.TokenRow picked = pickedToken > 0 ? data.tokens().get(pickedToken - 1) : null;
        int lw = 140;
        g.fill(lx, infoY, lx + lw, infoY + 58, DIM);
        g.fill(lx + 1, infoY + 1, lx + lw - 1, infoY + 57, SLOT);
        boolean assignedPick = picked != null && !picked.kind().isEmpty();
        if (picked == null) {
            small(g, Component.translatable("screen.bsp_teleport.admin.token_free").getString(), lx + 4, infoY + 4, MUTED);
        } else {
            small(g, Component.translatable("screen.bsp_teleport.admin.token_picked", com.mrgregles.bsp_teleport.access.TokenAssignment.roman(picked.token())).getString().toUpperCase(), lx + 4, infoY + 4, TQ);
            small(g, assignedPick ? clip(Component.translatable("screen.bsp_teleport.admin.kind." + picked.kind()).getString() + " " + picked.target(), lw - 8)
                    : Component.translatable("screen.bsp_teleport.admin.token_free").getString(), lx + 4, infoY + 13, assignedPick ? VIO : MUTED);
            if (assignedPick) {
                drawTokenPrices(g, picked, lx + 4, infoY + 22, lw - 8);
            }
            if (assignedPick && !data.readOnly()) {
                int n = picked.token();
                int bx = lx + lw - 4;
                bx = button(g, bx, infoY + 46, Component.translatable("screen.bsp_teleport.admin.clear").getString(), BAD, BAD, () -> send(AdminAction.TOKEN_CLEAR, String.valueOf(n))) - 2;
                bx = button(g, bx, infoY + 46, Component.translatable("screen.bsp_teleport.admin.full_stack").getString(), GOLD, GOLD, () -> send(AdminAction.TOKEN_STACK, n + ";full;0")) - 2;
                button(g, bx, infoY + 46, Component.translatable("screen.bsp_teleport.admin.rent_stack").getString(), GOLD, GOLD, () -> send(AdminAction.TOKEN_STACK, n + ";rent;0"));
            }
        }
        if (!assignedPick && tokenEdit != TokenEdit.HINT) {
            tokenEdit = TokenEdit.HINT;
            refreshBoxes();
        }
        // The box under the info (left: the hint, or a price or the rent length being typed) and the region box at the
        // foot of the targets (right): both act on the picked token.
        int rx = left + 10 + lw + 8, rw = W - 20 - lw - 8;
        boolean pricing = tokenEdit == TokenEdit.RENT_PRICE || tokenEdit == TokenEdit.FULL_PRICE;
        textBox.setX(lx);
        textBox.setY(infoY + 60);
        textBox.setWidth(lw - 30 - (pricing ? 40 : 0));
        textBox.setHint(Component.translatable(switch (tokenEdit) {
            case HINT -> "screen.bsp_teleport.admin.hint";
            case LENGTH -> "screen.bsp_teleport.admin.length_hint";
            default -> "screen.bsp_teleport.admin.price_hint";
        }));
        nameBox.setX(rx);
        nameBox.setY(top + H - 40);
        nameBox.setWidth(rw - 44);
        if (!data.readOnly() && picked != null) {
            int n = picked.token();
            AdminData.TokenRow row = picked;
            int sx = button(g, lx + lw, infoY + 61, Component.translatable("screen.bsp_teleport.admin.set").getString(), TQ, TQ, () -> saveTokenEdit(row)) - 2;
            if (pricing) {
                button(g, sx, infoY + 61, Component.translatable(editPieces ? "screen.bsp_teleport.shop.pieces" : "screen.bsp_teleport.shop.coins").getString(), GOLD, GOLD,
                        () -> editPieces = !editPieces);
            }
            button(g, rx + rw, top + H - 39, Component.translatable("screen.bsp_teleport.admin.assign_region").getString(), VIO, VIO, () -> {
                if (!nameBox.getValue().trim().isEmpty()) {
                    send(AdminAction.TOKEN_ASSIGN, n + ";region;" + nameBox.getValue().trim());
                    nameBox.setValue("");
                }
            });
        }
        // Right: the targets; click one to place the picked token there.
        small(g, Component.translatable("screen.bsp_teleport.admin.targets").getString().toUpperCase(), rx, y, MUTED);
        int ry = y + 10;
        int bottom = top + H - 44;
        int i = 0;
        for (Target t : targets()) {
            if (i++ < scroll) {
                continue;
            }
            if (ry + 20 > bottom) {
                break;
            }
            AdminData.TokenRow has = tokenOf(t.kind(), t.name());
            g.fill(rx, ry, rx + rw, ry + 18, has != null ? VIO : DIM);
            g.fill(rx + 1, ry + 1, rx + rw - 1, ry + 17, SLOT);
            if (has != null) {
                g.renderItem(new net.minecraft.world.item.ItemStack(com.mrgregles.bsp_teleport.registry.ModItems.ACCESS_TOKENS[has.token() - 1].get()), rx + 2, ry + 1);
            }
            small(g, clip(t.name(), rw - 50), rx + 22, ry + 3, TEXT); // audit: clip measures small text
            small(g, Component.translatable("screen.bsp_teleport.admin.kind." + t.kind()).getString() + (has != null ? "  " + com.mrgregles.bsp_teleport.access.TokenAssignment.roman(has.token()) : pickedToken > 0 ? "  " + Component.translatable("screen.bsp_teleport.admin.place").getString() : ""),
                    rx + 22, ry + 11, has != null ? VIO : pickedToken > 0 ? TQ : MUTED);
            if (!data.readOnly() && pickedToken > 0) {
                int n = pickedToken;
                hits.add(new Hit(rx, ry, rw, 18, () -> send(AdminAction.TOKEN_ASSIGN, n + ";" + t.kind() + ";" + t.name())));
            }
            ry += 20;
        }
    }

    /**
     * D185, D189: the picked token's prices, two rows. RENT on/off, - length +, price; FULL on/off, price. A click on a
     * price or the length types it in the box below; the keys step the length a day at a time (D191).
     */
    private void drawTokenPrices(GuiGraphics g, AdminData.TokenRow t, int x, int y, int w) {
        com.mrgregles.bsp_teleport.access.TokenPrice p = t.price();
        boolean edit = !data.readOnly();
        int n = t.token();
        for (boolean full : new boolean[]{false, true}) {
            int ry = full ? y + 12 : y;
            boolean on = p.sells(full);
            String tier = Component.translatable(full ? "screen.bsp_teleport.shop.full" : "screen.bsp_teleport.shop.rent").getString();
            String toggle = tier + " " + Component.translatable(on ? "screen.bsp_teleport.shop.on" : "screen.bsp_teleport.shop.off").getString();
            int after = button(g, x + keyWidth(toggle), ry, toggle, on ? TQ : DIM, on ? TQ : MUTED,
                    edit ? () -> send(AdminAction.TOKEN_PRICE, n + ";" + (full ? "full" : "rent") + ";" + !on + ";" + p.price(full) + ";" + p.pieces(full)) : null)
                    + keyWidth(toggle) + 3;
            if (!full) {
                // - length +
                after = button(g, after + keyWidth("-"), ry, "-", DIM, GOLD, edit ? () -> send(AdminAction.TOKEN_HOURS, n + ";" + Math.max(1, t.hours() - 24)) : null) + keyWidth("-") + 1;
                String len = com.mrgregles.bsp_teleport.access.TokenPrice.describeLength(t.hours());
                boolean typing = tokenEdit == TokenEdit.LENGTH && pickedToken == n;
                int lw = (int) (font.width(len) * 0.75f) + 4;
                small(g, len, after + 2, ry + 3, typing ? TQ : GOLD);
                if (edit) {
                    hits.add(new Hit(after, ry, lw, 12, () -> editToken(TokenEdit.LENGTH, t)));
                }
                after += lw + 1;
                button(g, after + keyWidth("+"), ry, "+", DIM, GOLD, edit ? () -> send(AdminAction.TOKEN_HOURS, n + ";" + Math.min(24 * 365, t.hours() + 24)) : null);
            }
            String amount = on ? costLabel(p.price(full), p.pieces(full)) : Component.translatable("screen.bsp_teleport.shop.no_price").getString();
            boolean typing = tokenEdit == (full ? TokenEdit.FULL_PRICE : TokenEdit.RENT_PRICE) && pickedToken == n;
            button(g, x + w, ry, amount, typing ? TQ : on ? GOLD : DIM, on ? GOLD : MUTED, edit ? () -> editToken(full ? TokenEdit.FULL_PRICE : TokenEdit.RENT_PRICE, t) : null);
        }
    }

    private void drawFooter(GuiGraphics g) {
        int y = top + H - 20;
        g.fill(left + 10, y - 2, left + W - 10, y - 1, DIM);
        if (data.singlePlayer()) {
            small(g, clip(Component.translatable("screen.bsp_teleport.admin.single_player").getString(), W - 20), left + 10, y + 2, MUTED);
            return;
        }
        small(g, clip(data.server() + "   " + data.storage(), W - 20), left + 10, y + 2, MUTED);
        boolean listening = data.messaging().contains("listening") && !data.messaging().contains("not listening");
        small(g, clip(data.messaging(), W - 20), left + 10, y + 10, listening ? OK : MUTED);
    }

    private void drawConfirm(GuiGraphics g) {
        int cw = 220, ch = 56;
        int cx = left + (W - cw) / 2, cy = top + (H - ch) / 2;
        g.fill(left, top, left + W, top + H, 0xA0000000);
        g.fill(cx - 1, cy - 1, cx + cw + 1, cy + ch + 1, GOLD);
        g.fill(cx, cy, cx + cw, cy + ch, BG);
        List<net.minecraft.util.FormattedCharSequence> lines = font.split(Component.literal(confirm.question()), cw - 16);
        int ty = cy + 8;
        for (net.minecraft.util.FormattedCharSequence line : lines) {
            g.drawString(font, line, cx + 8, ty, TEXT, false);
            ty += 10;
        }
        hits.clear(); // only the popup's buttons answer while it is up
        int bx = cx + cw - 8;
        bx = button(g, bx, cy + ch - 18, Component.translatable("screen.bsp_teleport.admin.no").getString(), DIM, MUTED, () -> confirm = null) - 4;
        Confirm c = confirm;
        button(g, bx, cy + ch - 18, Component.translatable("screen.bsp_teleport.admin.yes").getString(), OK, OK, () -> {
            confirm = null;
            c.yes().run();
        });
    }

    private void ask(String question, Runnable yes) {
        confirm = new Confirm(question, yes);
    }

    // Pieces

    private int keyWidth(String label) {
        return (int) (font.width(label.toUpperCase()) * 0.75f) + 8;
    }

    private int button(GuiGraphics g, int rightX, int y, String label, int border, int colour, @Nullable Runnable action) {
        int w = keyWidth(label);
        int x = rightX - w;
        g.fill(x, y, x + w, y + 12, border);
        g.fill(x + 1, y + 1, x + w - 1, y + 11, SLOT);
        small(g, label.toUpperCase(), x + 4, y + 3, colour);
        if (action != null) {
            hits.add(new Hit(x, y, w, 12, action));
        }
        return x;
    }

    private void small(GuiGraphics g, String text, int x, int y, int colour) {
        g.pose().pushPose();
        g.pose().scale(0.75f, 0.75f, 1f);
        g.drawString(font, text, (int) (x / 0.75f), (int) (y / 0.75f), colour, false);
        g.pose().popPose();
    }

    private void line(GuiGraphics g, int x1, int y1, int x2, int y2, int colour) {
        int steps = Math.max(Math.abs(x2 - x1), Math.abs(y2 - y1));
        for (int i = 0; i <= steps; i += 2) {
            int x = x1 + (x2 - x1) * i / Math.max(1, steps), y = y1 + (y2 - y1) * i / Math.max(1, steps);
            g.fill(x, y, x + 1, y + 1, colour);
        }
    }

    private String clip(String text, int maxWidth) {
        if (font.width(text) * 0.75f <= maxWidth) {
            return text;
        }
        while (text.length() > 3 && font.width(text + "...") * 0.75f > maxWidth) {
            text = text.substring(0, text.length() - 1);
        }
        return text + "...";
    }

    private static int parse(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // Input

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        mx /= scale;
        my /= scale;
        if (button == 0) {
            for (Hit hit : new ArrayList<>(hits)) {
                if (hit.contains(mx, my)) {
                    hit.action().run();
                    return true;
                }
            }
            if (confirm != null) {
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        return super.mouseReleased(mx / scale, my / scale, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        return super.mouseDragged(mx / scale, my / scale, button, dx / scale, dy / scale);
    }

    @Override
    public void mouseMoved(double mx, double my) {
        super.mouseMoved(mx / scale, my / scale);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double delta) {
        AdminData.ServerRow sel = selected();
        int count = switch (tab) {
            case NETWORK -> sel == null ? 0 : sel.players().size();
            case SETTINGS -> data.settings().size();
            case WARPS -> data.warps().size();
            case PORTALS -> portalMap ? 0 : data.portals().size() + (int) data.portals().stream().map(AdminData.PortalEntry::server).distinct().count();
            case TOKENS -> targets().size();
        };
        scroll = Math.max(0, Math.min(Math.max(0, count - 1), scroll - (int) Math.signum(delta)));
        return true;
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (confirm != null && key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            confirm = null;
            return true;
        }
        if (costWarp != null && confirm == null) {
            if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
                closeCost();
                return true;
            }
            if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || key == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) {
                saveCost();
                return true;
            }
        }
        if (tab == Tab.TOKENS && textBox.isFocused() && confirm == null && pickedToken > 0) {
            AdminData.TokenRow t = data.tokens().get(pickedToken - 1);
            if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER || key == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) {
                saveTokenEdit(t);
                return true;
            }
            if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE && tokenEdit != TokenEdit.HINT) {
                editToken(TokenEdit.HINT, t);
                return true;
            }
        }
        if (!nameBox.isFocused() && !textBox.isFocused() && minecraft.options.keyInventory.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }
}
