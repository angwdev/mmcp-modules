package net.angw.mmcp.modules.luckperms;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import net.angw.mmcp.api.Addon;
import net.angw.mmcp.api.AddonServices;
import net.angw.mmcp.api.MmcpApi;
import net.angw.mmcp.api.Args;
import net.angw.mmcp.api.CallContext;
import net.angw.mmcp.api.Effect;
import net.angw.mmcp.api.ErrorCode;
import net.angw.mmcp.api.Schema;
import net.angw.mmcp.api.ToolDef;
import net.angw.mmcp.api.ToolError;
import net.angw.mmcp.api.ToolResult;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.cacheddata.CachedMetaData;
import net.luckperms.api.context.ImmutableContextSet;
import net.luckperms.api.model.PermissionHolder;
import net.luckperms.api.model.group.Group;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.Node;
import net.luckperms.api.node.NodeBuilder;
import net.luckperms.api.node.NodeType;
import net.luckperms.api.node.ScopedNode;
import net.luckperms.api.node.matcher.NodeMatcher;
import net.luckperms.api.node.types.InheritanceNode;
import net.luckperms.api.node.types.MetaNode;
import net.luckperms.api.node.types.PermissionNode;
import net.luckperms.api.node.types.PrefixNode;
import net.luckperms.api.node.types.RegexPermissionNode;
import net.luckperms.api.node.types.SuffixNode;
import net.luckperms.api.query.QueryOptions;
import net.luckperms.api.track.Track;
import net.luckperms.api.util.Tristate;

/** luckperms_query (READ), luckperms_edit (WRITE), luckperms_delete (DESTRUCTIVE). Futures only, never on main. */
public final class LuckPermsModule implements Addon {
    private static final Pattern GROUP_NAME = Pattern.compile("[a-z0-9_\\-]{1,36}");
    private static final List<String> QUERY = List.of("user", "group", "groups", "tracks", "check", "search");
    private static final List<String> EDIT = List.of("add_permission", "remove_permission", "add_parent", "remove_parent",
            "set_prefix", "remove_prefix", "set_suffix", "remove_suffix", "set_meta", "unset_meta", "create_group");

    private AddonServices s;
    private volatile LuckPerms lp;


    @Override
    public String id() {
        return "luckperms";
    }

    @Override
    public String apiVersion() {
        return MmcpApi.VERSION;
    }

    @Override
    public List<String> targetPlugins() {
        return List.of("LuckPerms");
    }

    @Override
    public void enable(AddonServices s) {
        this.s = s;
    }

    @Override
    public void probe() {
        LuckPerms api = LuckPermsProvider.get();
        api.getUserManager();
        api.getGroupManager().getLoadedGroups();
        api.getTrackManager().getLoadedTracks();
        api.getContextManager().getStaticQueryOptions();
        lp = api;
    }

    @Override
    public void disable() {
        lp = null;
    }

    private LuckPerms api() {
        LuckPerms l = lp;
        if (l == null) throw new ToolError(ErrorCode.PLUGIN_UNAVAILABLE, "LuckPerms is not available.");
        return l;
    }

    @Override
    public List<ToolDef> tools() {
        Schema ctxSchema = Schema.anyObject("Contexts as {\"server\": \"...\", \"world\": \"...\"} (string values)");
        return List.of(
                ToolDef.builder("luckperms_query")
                        .title("LuckPerms: query")
                        .description("""
                                Reads LuckPerms permissions, groups, ranks and what a player can do. Actions:
                                - user {player}: primary group, parent groups, direct permissions, prefix/suffix/meta (include_inherited adds the resolved inherited permissions)
                                - group {group}: weight, display name, parents, permissions, prefix/suffix, meta
                                - groups: all groups with weights
                                - tracks: all tracks and their groups
                                - check {player, permission, context?}: effective result (true/false/undefined) for that player
                                - search {permission}: users and groups holding exactly that node
                                player is a name known to LuckPerms or a UUID.""")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("What to read", QUERY))
                                .prop("player", Schema.string("Player name or UUID"))
                                .prop("group", Schema.string("Group name"))
                                .prop("permission", Schema.string("Permission node"))
                                .prop("context", ctxSchema)
                                .prop("include_inherited", Schema.bool("user: also list resolved inherited permissions"))
                                .prop("limit", Schema.integer("Max nodes to list (the server sets the default and max: 100 and 500 unless changed)").min(1)))
                        .effect(Effect.READ)
                        .handler(this::query),
                ToolDef.builder("luckperms_edit")
                        .title("LuckPerms: edit")
                        .description("""
                                Grants or removes permissions, groups and meta for one player or group (LuckPerms). Actions:
                                - add_permission / remove_permission {permission, value?=true, duration_seconds?, context?}
                                - add_parent / remove_parent {parent_group, duration_seconds?, context?}: group membership (inheritance)
                                - set_prefix / set_suffix {text, priority?=100, duration_seconds?, context?}; remove_prefix / remove_suffix {priority?} (all of that kind if omitted)
                                - set_meta {key, value, context?}; unset_meta {key}
                                - create_group {group, weight?, display_name?} (target = the new group)
                                Granting wildcards ('*', 'x.*'), nodes on the server's escalation list (by default luckperms.*, \
                                mmcp.* and op-level command nodes), or a parent group holding them is refused here (privilege \
                                escalation is ADMIN: use command_run with /lp).""")
                        .schema(Schema.object()
                                .req("action", Schema.enumOf("Change to make", EDIT))
                                .prop("player", Schema.string("Target player name or UUID"))
                                .prop("group", Schema.string("Target group name"))
                                .prop("permission", Schema.string("Permission node"))
                                .prop("value", Schema.bool("Node value (default true; false = explicit deny)"))
                                .prop("parent_group", Schema.string("Group to add/remove as parent"))
                                .prop("text", Schema.string("Prefix/suffix text (legacy & or MiniMessage as your chat plugin expects)"))
                                .prop("priority", Schema.integer("Prefix/suffix priority (default 100)"))
                                .prop("key", Schema.string("Meta key"))
                                .prop("meta_value", Schema.string("Meta value"))
                                .prop("weight", Schema.integer("Group weight"))
                                .prop("display_name", Schema.string("Group display name"))
                                .prop("duration_seconds", Schema.integer("Make the node temporary").min(1))
                                .prop("context", ctxSchema))
                        .effect(Effect.WRITE)
                        .handler(this::edit),
                ToolDef.builder("luckperms_delete")
                        .title("LuckPerms: delete group")
                        .description("Deletes a LuckPerms group (two-step: preview with member count, then confirm).")
                        .schema(s.withConfirm(Schema.object().req("group", Schema.string("Group to delete"))))
                        .effect(Effect.DESTRUCTIVE)
                        .handler(s.twoStep("luckperms_delete", this::deletePreview, this::delete)));
    }

    // ------------------------------------------------------------------ query

    private ToolResult query(Args a, CallContext ctx) throws Exception {
        LuckPerms l = api();
        int max = s.config().getInt("query.max-limit", 500, 1, 10_000);
        int limit = a.intIn("limit", Math.min(s.config().getInt("query.default-limit", 100, 1, 10_000), max), 1, max);
        Map<String, Object> out = new LinkedHashMap<>();
        switch (a.action("action", QUERY)) {
            case "user" -> {
                User u = loadUser(l, a.nonBlank("player"));
                out.put("user", describeUser(l, u, a.bool("include_inherited", false), limit));
            }
            case "group" -> out.put("group", describeGroup(loadGroup(l, a.nonBlank("group")), limit));
            case "groups" -> {
                get(l.getGroupManager().loadAllGroups());
                List<Map<String, Object>> gs = new ArrayList<>();
                l.getGroupManager().getLoadedGroups().stream()
                        .sorted(Comparator.comparingInt((Group g) -> g.getWeight().orElse(0)).reversed())
                        .forEach(g -> {
                            Map<String, Object> m = new LinkedHashMap<>();
                            m.put("name", g.getName());
                            g.getWeight().ifPresent(w -> m.put("weight", w));
                            if (g.getDisplayName() != null) m.put("display_name", g.getDisplayName());
                            m.put("parents", g.getNodes(NodeType.INHERITANCE).stream().map(InheritanceNode::getGroupName).toList());
                            m.put("permission_nodes", g.getNodes(NodeType.PERMISSION).size());
                            gs.add(m);
                        });
                out.put("groups", gs);
            }
            case "tracks" -> {
                get(l.getTrackManager().loadAllTracks());
                List<Map<String, Object>> ts = new ArrayList<>();
                for (Track t : l.getTrackManager().getLoadedTracks()) {
                    ts.add(Map.of("name", t.getName(), "groups", t.getGroups()));
                }
                out.put("tracks", ts);
            }
            case "check" -> {
                User u = loadUser(l, a.nonBlank("player"));
                String perm = a.nonBlank("permission");
                QueryOptions qo = queryOptions(l, u, a);
                Tristate t = u.getCachedData().getPermissionData(qo).checkPermission(perm);
                out.put("player", u.getUsername());
                out.put("permission", perm);
                out.put("result", t.name().toLowerCase(Locale.ROOT));
                out.put("allowed", t.asBoolean());
                out.put("contexts", qo.context().toMap());
            }
            case "search" -> {
                String perm = a.nonBlank("permission");
                var matcher = NodeMatcher.key(perm);
                Map<UUID, ? extends Collection<? extends Node>> users = get(l.getUserManager().searchAll(matcher));
                Map<String, ? extends Collection<? extends Node>> groups = get(l.getGroupManager().searchAll(matcher));
                // One username lookup per listed user, all started before the first is awaited.
                Map<UUID, CompletableFuture<String>> names = new LinkedHashMap<>();
                int rows = 0;
                for (var e : users.entrySet()) {
                    if (rows >= limit) break;
                    names.put(e.getKey(), l.getUserManager().lookupUsername(e.getKey()));
                    rows += e.getValue().size();
                }
                List<Map<String, Object>> us = new ArrayList<>();
                for (var e : names.entrySet()) {
                    String name = get(e.getValue());
                    for (Node n : users.get(e.getKey())) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("uuid", e.getKey().toString());
                        if (name != null) m.put("name", name);
                        m.putAll(nodeInfo(n));
                        us.add(m);
                    }
                }
                List<Map<String, Object>> gs = new ArrayList<>();
                for (var e : groups.entrySet()) {
                    for (Node n : e.getValue()) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("group", e.getKey());
                        m.putAll(nodeInfo(n));
                        gs.add(m);
                    }
                }
                out.put("users", us);
                if (users.size() > limit) out.put("users_truncated", users.size());
                out.put("groups", gs);
            }
            default -> throw new IllegalStateException();
        }
        return ToolResult.of(out);
    }

    private Map<String, Object> describeUser(LuckPerms l, User u, boolean inherited, int limit) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", u.getUsername());
        m.put("uuid", u.getUniqueId().toString());
        m.put("primary_group", u.getPrimaryGroup());
        m.put("parents", nodes(u.getNodes(NodeType.INHERITANCE), limit));
        m.put("permissions", nodes(u.getNodes(NodeType.PERMISSION), limit));
        QueryOptions qo = l.getContextManager().getQueryOptions(u).orElse(l.getContextManager().getStaticQueryOptions());
        m.put("inherited_groups", u.getInheritedGroups(qo).stream().map(Group::getName).toList());
        CachedMetaData meta = u.getCachedData().getMetaData(qo);
        if (meta.getPrefix() != null) m.put("prefix", meta.getPrefix());
        if (meta.getSuffix() != null) m.put("suffix", meta.getSuffix());
        if (!meta.getMeta().isEmpty()) m.put("meta", meta.getMeta());
        if (inherited) {
            Collection<PermissionNode> all = u.resolveInheritedNodes(NodeType.PERMISSION, qo);
            m.put("inherited_permissions", nodes(all, limit));
            m.put("inherited_permission_count", all.size());
        }
        return m;
    }

    private Map<String, Object> describeGroup(Group g, int limit) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", g.getName());
        g.getWeight().ifPresent(w -> m.put("weight", w));
        if (g.getDisplayName() != null) m.put("display_name", g.getDisplayName());
        m.put("parents", nodes(g.getNodes(NodeType.INHERITANCE), limit));
        m.put("permissions", nodes(g.getNodes(NodeType.PERMISSION), limit));
        m.put("prefixes", nodes(g.getNodes(NodeType.PREFIX), limit));
        m.put("suffixes", nodes(g.getNodes(NodeType.SUFFIX), limit));
        m.put("meta", nodes(g.getNodes(NodeType.META), limit));
        return m;
    }

    private static List<Map<String, Object>> nodes(Collection<? extends Node> ns, int limit) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Node n : ns) {
            if (out.size() >= limit) break;
            out.add(nodeInfo(n));
        }
        return out;
    }

    private static Map<String, Object> nodeInfo(Node n) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("node", n.getKey());
        if (!n.getValue()) m.put("value", false);
        if (!n.getContexts().isEmpty()) m.put("context", n.getContexts().toMap());
        Instant exp = n.getExpiry();
        if (exp != null) m.put("expires", exp.toString());
        return m;
    }

    // ------------------------------------------------------------------ edit

    private ToolResult edit(Args a, CallContext ctx) throws Exception {
        LuckPerms l = api();
        String action = a.action("action", EDIT);
        if (action.equals("create_group")) {
            String name = a.nonBlank("group").toLowerCase(Locale.ROOT);
            if (!GROUP_NAME.matcher(name).matches()) throw ToolError.invalid("Group names are 1-36 of a-z 0-9 _ -");
            if (get(l.getGroupManager().loadGroup(name)).isPresent()) throw ToolError.invalid("Group '" + name + "' already exists");
            Group g = get(l.getGroupManager().createAndLoadGroup(name));
            Integer weight = a.has("weight") ? a.integer("weight") : null;
            String display = a.optString("display_name", null);
            if (weight != null || display != null) {
                get(l.getGroupManager().modifyGroup(name, gr -> {
                    if (weight != null) gr.data().add(Node.builder("weight." + weight).build());
                    if (display != null) gr.data().add(Node.builder("displayname." + display).build());
                }));
            }
            return ToolResult.of(Map.of("created", g.getName()));
        }

        boolean isUser = a.has("player");
        boolean isGroup = a.has("group");
        if (isUser == isGroup) throw ToolError.invalid("Give exactly one target: player or group");
        ImmutableContextSet contexts = contexts(a);
        Duration dur = a.has("duration_seconds") ? Duration.ofSeconds(a.intIn("duration_seconds", 1, 1, Integer.MAX_VALUE)) : null;

        Node node = null;
        boolean add = true;
        String removeKind = null;
        int removePriority = Integer.MIN_VALUE;
        String unsetMeta = null;
        switch (action) {
            case "add_permission", "remove_permission" -> {
                String perm = a.nonBlank("permission");
                boolean value = a.bool("value", true);
                add = action.startsWith("add");
                requirePlainPermission(perm, add);
                if (add && value) guardPermission(perm);
                node = withCommon(PermissionNode.builder(perm).value(value), dur, contexts).build();
            }
            case "add_parent", "remove_parent" -> {
                String parent = a.nonBlank("parent_group").toLowerCase(Locale.ROOT);
                add = action.startsWith("add");
                Group pg = get(l.getGroupManager().loadGroup(parent)).orElseThrow(() -> ToolError.notFound("No group '" + parent + "'"));
                if (add) guardGroup(l, pg);
                node = withCommon(InheritanceNode.builder(parent), dur, contexts).build();
            }
            case "set_prefix" -> node = withCommon(PrefixNode.builder(a.string("text"), a.optInt("priority", 100)), dur, contexts).build();
            case "set_suffix" -> node = withCommon(SuffixNode.builder(a.string("text"), a.optInt("priority", 100)), dur, contexts).build();
            case "remove_prefix", "remove_suffix" -> {
                removeKind = action.endsWith("prefix") ? "prefix" : "suffix";
                if (a.has("priority")) removePriority = a.integer("priority");
            }
            case "set_meta" -> {
                String key = a.nonBlank("key");
                node = withCommon(MetaNode.builder(key, a.string("meta_value")), dur, contexts).build();
                unsetMeta = key; // replace existing values for the key
            }
            case "unset_meta" -> unsetMeta = a.nonBlank("key");
            default -> throw new IllegalStateException();
        }

        final Node fNode = node;
        final boolean fAdd = add;
        final String fRemoveKind = removeKind;
        final int fPriority = removePriority;
        final String fMeta = unsetMeta;
        final String[] resultMsg = new String[1];
        Consumer<PermissionHolder> change = h -> {
            if (fMeta != null) h.data().clear(n -> n instanceof MetaNode mn && mn.getMetaKey().equalsIgnoreCase(fMeta));
            if (fRemoveKind != null) {
                h.data().clear(n -> (fRemoveKind.equals("prefix") ? n instanceof PrefixNode : n instanceof SuffixNode)
                        && (fPriority == Integer.MIN_VALUE || priority(n) == fPriority));
                resultMsg[0] = "removed";
                return;
            }
            if (fNode == null) {
                resultMsg[0] = "removed";
                return;
            }
            var r = fAdd ? h.data().add(fNode) : h.data().remove(fNode);
            resultMsg[0] = r.toString().toLowerCase(Locale.ROOT);
        };
        String target;
        if (isUser) {
            UUID id = resolveUuid(l, a.nonBlank("player"));
            ctx.requireOwner(id, "permissions");
            get(l.getUserManager().modifyUser(id, change::accept));
            target = "user " + a.string("player");
        } else {
            String g = a.nonBlank("group").toLowerCase(Locale.ROOT);
            if (get(l.getGroupManager().loadGroup(g)).isEmpty()) throw ToolError.notFound("No group '" + g + "'");
            get(l.getGroupManager().modifyGroup(g, change::accept));
            target = "group " + g;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("target", target);
        out.put("action", action);
        if (fNode != null) out.putAll(nodeInfo(fNode));
        out.put("result", resultMsg[0]);
        return ToolResult.of(out);
    }

    private static int priority(Node n) {
        if (n instanceof PrefixNode p) return p.getPriority();
        if (n instanceof SuffixNode sfx) return sfx.getPriority();
        return 0;
    }

    private static <N extends ScopedNode<N, B>, B extends NodeBuilder<N, B>> B withCommon(B b, Duration d, ImmutableContextSet c) {
        if (d != null) b.expiry(d);
        if (!c.isEmpty()) b.context(c);
        return b;
    }

    /** Nodes that amount to privilege escalation: refused at WRITE. The lists are read on every call (reloadable). */
    private boolean sensitive(String perm) {
        return PermissionKeys.sensitive(perm, s.config().getStringList("guard.escalating-nodes", PermissionKeys.ESCALATING),
                s.config().getStringList("guard.protected-prefixes", PermissionKeys.PROTECTED_PREFIXES));
    }

    /**
     * LuckPerms reads some keys as something other than a permission (group.x is membership, prefix.10.x a
     * prefix, r=... a regex). add_permission and remove_permission take plain permissions only: the
     * other kinds have their own, guarded actions, and a regex node can match anything.
     */
    private static void requirePlainPermission(String perm, boolean add) {
        NodeBuilder<?, ?> kind = Node.builder(perm);
        if (kind instanceof PermissionNode.Builder) return;
        if (kind instanceof RegexPermissionNode.Builder) {
            throw new ToolError(ErrorCode.TIER_DENIED, "'" + perm + "' is a regex node: it can match any permission and needs ADMIN.",
                    "If ADMIN is enabled, use command_run with /lp ... permission set.");
        }
        String use = kind instanceof InheritanceNode.Builder ? (add ? "add_parent" : "remove_parent") + " with parent_group"
                : kind instanceof PrefixNode.Builder ? (add ? "set_prefix" : "remove_prefix")
                : kind instanceof SuffixNode.Builder ? (add ? "set_suffix" : "remove_suffix")
                : kind instanceof MetaNode.Builder ? (add ? "set_meta" : "unset_meta")
                : null;
        throw ToolError.invalid("'" + perm + "' is not a plain permission to LuckPerms; " + (use != null ? "use action " + use + "."
                : "a group's weight and display name are set with create_group, or with command_run /lp if ADMIN is enabled."));
    }

    private void guardPermission(String perm) {
        if (sensitive(perm)) {
            throw new ToolError(ErrorCode.TIER_DENIED, "Granting '" + perm + "' is privilege escalation and needs ADMIN.",
                    "If ADMIN is enabled, use command_run with /lp ... permission set.");
        }
    }

    private void guardGroup(LuckPerms l, Group g) {
        QueryOptions qo = l.getContextManager().getStaticQueryOptions();
        List<String> escalating = s.config().getStringList("guard.escalating-nodes", PermissionKeys.ESCALATING);
        List<String> prefixes = s.config().getStringList("guard.protected-prefixes", PermissionKeys.PROTECTED_PREFIXES);
        for (PermissionNode n : g.resolveInheritedNodes(NodeType.PERMISSION, qo)) {
            if (n.getValue() && PermissionKeys.sensitive(n.getPermission(), escalating, prefixes)) {
                throw new ToolError(ErrorCode.TIER_DENIED, "Group '" + g.getName() + "' grants '" + n.getPermission()
                        + "'; adding members to it is privilege escalation and needs ADMIN.",
                        "If ADMIN is enabled, use command_run with /lp user <name> parent add <group>.");
            }
        }
        // Regex nodes are a type of their own, not among the permission nodes above.
        for (RegexPermissionNode n : g.resolveInheritedNodes(NodeType.REGEX_PERMISSION, qo)) {
            if (n.getValue()) {
                throw new ToolError(ErrorCode.TIER_DENIED, "Group '" + g.getName() + "' grants the regex node '" + n.getKey()
                        + "'; adding members to it is privilege escalation and needs ADMIN.",
                        "If ADMIN is enabled, use command_run with /lp user <name> parent add <group>.");
            }
        }
    }

    // ------------------------------------------------------------------ delete

    private Map<String, Object> deletePreview(Args a, CallContext ctx) throws Exception {
        LuckPerms l = api();
        Group g = loadGroup(l, a.nonBlank("group"));
        if (g.getName().equals("default")) throw ToolError.invalid("The default group cannot be deleted.");
        var members = get(l.getUserManager().searchAll(NodeMatcher.key(InheritanceNode.builder(g.getName()).build())));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("group", g.getName());
        m.put("direct_members", members.size());
        m.put("permission_nodes", g.getNodes(NodeType.PERMISSION).size());
        return m;
    }

    private ToolResult delete(Args a, CallContext ctx) throws Exception {
        LuckPerms l = api();
        Group g = loadGroup(l, a.nonBlank("group"));
        if (g.getName().equals("default")) throw ToolError.invalid("The default group cannot be deleted.");
        get(l.getGroupManager().deleteGroup(g));
        return ToolResult.of(Map.of("deleted", g.getName()));
    }

    // ------------------------------------------------------------------ helpers

    private QueryOptions queryOptions(LuckPerms l, User u, Args a) {
        ImmutableContextSet c = contexts(a);
        if (!c.isEmpty()) return QueryOptions.contextual(c);
        return l.getContextManager().getQueryOptions(u).orElse(l.getContextManager().getStaticQueryOptions());
    }

    private static ImmutableContextSet contexts(Args a) {
        Args c = a.optObject("context");
        ImmutableContextSet.Builder b = ImmutableContextSet.builder();
        if (c != null) {
            c.raw().forEach((k, v) -> {
                if (!(v instanceof String sv) || sv.isBlank()) throw ToolError.invalid("context values must be non-empty strings");
                b.add(k, sv);
            });
        }
        return b.build();
    }

    private UUID resolveUuid(LuckPerms l, String player) throws Exception {
        try {
            return UUID.fromString(player);
        } catch (IllegalArgumentException ignored) {
            // a name
        }
        UUID id = get(l.getUserManager().lookupUniqueId(player));
        if (id == null) throw ToolError.notFound("LuckPerms has never seen a player named '" + player + "'", "Use the UUID, or check the spelling.");
        return id;
    }

    private User loadUser(LuckPerms l, String player) throws Exception {
        return get(l.getUserManager().loadUser(resolveUuid(l, player)));
    }

    private Group loadGroup(LuckPerms l, String name) throws Exception {
        Optional<Group> g = get(l.getGroupManager().loadGroup(name.toLowerCase(Locale.ROOT)));
        return g.orElseThrow(() -> ToolError.notFound("No group '" + name + "'"));
    }

    private <T> T get(CompletableFuture<T> f) throws Exception {
        long timeoutMs = s.config().getLong("timeouts.request-ms", 10_000, 1_000, 300_000);
        try {
            return f.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new ToolError(ErrorCode.TIMEOUT_MAY_COMPLETE, "LuckPerms did not answer within " + timeoutMs + " ms.");
        } catch (ExecutionException e) {
            Throwable c = e.getCause();
            if (c instanceof ToolError te) throw te;
            throw new ToolError(ErrorCode.INTERNAL, "LuckPerms: " + c);
        }
    }
}
