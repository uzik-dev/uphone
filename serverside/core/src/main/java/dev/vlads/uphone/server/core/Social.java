package dev.vlads.uphone.server.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The feed with its comments, stories, ideas, scores and the week's health numbers. */
final class Social {
    private static final int FEED_PAGE = 10, FEED_KEEP = 300, FEED_PER_HOUR = 5, FEED_ALL_PER_HOUR = 30, FEED_TEXT = 140;
    private static final int COMMENT_TEXT = 140, COMMENTS_PER_HOUR = 30, COMMENTS_PER_POST = 100, LIKES_PER_HOUR = 200;
    private static final int VIDEO_PARTS = 4, VIDEOS_KEEP = 30, VIDEOS_PER_HOUR = 2;
    private static final long HOUR = 3_600_000, DAY = 86_400_000;
    private static final int STORIES_PER_NICK = 10, STORIES_ALL = 300, AUDIENCE = 100;
    private static final int MAX_IDEA = 500, IDEAS_PER_DAY = 5, IDEAS_KEPT = 500;
    private static final List<String> IDEA_STATUSES = List.of("new", "accepted", "done", "declined");
    private static final List<String> SCORE_GAMES = List.of("runner");
    private static final int MAX_SCORE = 1_000_000, SCORES_KEPT = 200;
    private static final Pattern VIDEO_ID = Pattern.compile("f-v(\\d{1,12})\\.(\\d)");
    private static final Pattern STORY_ID = Pattern.compile("f-s(\\d{1,12})");

    private final Hub hub;

    Social(Hub hub) {
        this.hub = hub;
    }

    private State state() {
        return hub.state;
    }

    // ---- the feed ----

    private State.Post post(Long id) {
        if (id != null) for (State.Post p : state().feed) if (p.id == id) return p;
        return null;
    }

    /** A post this player may see, or null. */
    private State.Post seen(Session s, Long id) {
        State.Post p = post(id);
        return p != null && !hub.apart(s.nick, p.nick) ? p : null;
    }

    private JsonObject postJson(Session s, State.Post p) {
        JsonObject o = new JsonObject();
        o.addProperty("id", p.id);
        o.addProperty("from", p.nick);
        o.addProperty("text", p.text);
        o.addProperty("photo", p.photo == null ? "" : "f-" + p.photo);
        o.addProperty("w", p.w);
        o.addProperty("h", p.h);
        o.addProperty("ts", p.ts);
        o.addProperty("likes", p.likes.size());
        o.addProperty("liked", p.likes.contains(s.key));
        o.addProperty("comments", p.comments.stream().filter(c -> !hub.apart(s.nick, c.nick)).count());
        o.addProperty("video", p.video.size());
        return o;
    }

    private static JsonObject gone(Long id) {
        JsonObject o = Json.obj("feed_gone");
        o.addProperty("id", id == null ? -1 : id);
        return o;
    }

    void feed(Session s, JsonObject m) {
        Long asked = Json.whole(m, "before");
        long before = asked != null && asked > 0 ? asked : 0;
        JsonArray posts = new JsonArray();
        for (int i = state().feed.size() - 1; i >= 0 && posts.size() < FEED_PAGE; i--) {
            State.Post p = state().feed.get(i);
            if (before > 0 && p.id >= before || hub.apart(s.nick, p.nick) || !s.plain && p.photo == null) continue;
            posts.add(postJson(s, p));
        }
        JsonObject o = Json.obj("feed");
        o.addProperty("before", before);
        o.add("posts", posts);
        o.addProperty("more", posts.size() == FEED_PAGE);
        hub.send(s, o);
    }

    private static String nonce(JsonObject m) {
        return Json.cut(Json.str(m, "nonce", ""), 40);
    }

    private void feedError(Session s, String code, String nonce) {
        JsonObject o = Json.of("feed_error", code);
        if (nonce != null) o.addProperty("nonce", nonce);
        hub.send(s, o);
    }

    /** A part of the video of a post that is about to be made; kept in memory until the post. */
    void part(Session s, JsonObject m) {
        String nonce = nonce(m);
        int i = Json.within(m, "i", 0, VIDEO_PARTS - 1, -1);
        byte[] bytes = Json.base64(Json.str(m, "data"));
        if (nonce.isEmpty() || i < 0 || bytes == null || bytes.length == 0 || bytes.length > Chats.MAX_MEDIA) {
            feedError(s, "bad_video", nonce);
            return;
        }
        if (!nonce.equals(s.partsNonce)) {
            s.parts.clear();
            s.partsNonce = nonce;
        }
        s.parts.put(i, bytes);
    }

    void post(Session s, JsonObject m) {
        String nonce = nonce(m);
        String data = Json.str(m, "data", ""), text = Json.oneLine(Json.str(m, "text"), FEED_TEXT);
        if (m.has("data") && Json.str(m, "data") == null || m.has("text") && Json.str(m, "text") == null) {
            feedError(s, "bad_post", nonce);
            return;
        }
        boolean bare = data.isEmpty();
        long videoParts = Json.within(m, "video", 0, Integer.MAX_VALUE, 0);
        byte[] bytes = null;
        if (bare) {
            if (text.isEmpty() || videoParts > 0) {
                feedError(s, "bad_post", nonce);
                return;
            }
        } else {
            bytes = Json.base64(data);
            if (bytes == null || bytes.length > Chats.MAX_MEDIA || !Json.jpeg(bytes)) {
                feedError(s, "bad_photo", nonce);
                return;
            }
        }
        List<byte[]> video = new ArrayList<>();
        if (videoParts > 0) {
            if (videoParts > VIDEO_PARTS) {
                feedError(s, "bad_post", nonce);
                return;
            }
            for (int i = 0; i < videoParts && nonce.equals(s.partsNonce); i++) if (s.parts.containsKey(i)) video.add(s.parts.get(i));
            if (video.size() != videoParts) {
                feedError(s, "failed", nonce);
                return;
            }
        }
        long now = hub.now();
        if (state().log.getOrDefault("feed:", List.of()).stream().filter(t -> t > now - HOUR).count() >= FEED_ALL_PER_HOUR) {
            feedError(s, "busy", nonce);
            return;
        }
        if (videoParts > 0 && hub.over("video", s.key, VIDEOS_PER_HOUR, HOUR)) {
            feedError(s, "video_limit", nonce);
            return;
        }
        if (hub.over("feed", s.key, FEED_PER_HOUR, HOUR)) {
            feedError(s, "limit", nonce);
            return;
        }
        hub.over("feed", "", FEED_ALL_PER_HOUR, HOUR); // and among all players
        State.Post p = new State.Post();
        p.id = hub.nextId();
        p.ts = now;
        p.nick = s.nick;
        p.text = text;
        if (!bare) {
            p.photo = hub.store.put(bytes);
            p.w = Json.within(m, "w", 1, 4096, 0);
            p.h = Json.within(m, "h", 1, 4096, 0);
        }
        for (byte[] one : video) p.video.add(hub.store.put(one));
        if (!bare && p.photo == null || p.video.contains(null)) {
            remove(p);
            feedError(s, "failed", nonce);
            return;
        }
        state().feed.add(p);
        s.parts.clear();
        // The oldest videos and posts go, so that they do not fill the disk.
        List<State.Post> videos = state().feed.stream().filter(x -> !x.video.isEmpty()).toList();
        for (int i = 0; i < videos.size() - VIDEOS_KEEP; i++) remove(videos.get(i));
        while (state().feed.size() > FEED_KEEP) remove(state().feed.getFirst());
        JsonObject o = Json.obj("feed_posted");
        o.addProperty("nonce", nonce);
        o.add("post", postJson(s, p));
        hub.send(s, o);
    }

    private void remove(State.Post p) {
        hub.store.delete(p.photo);
        p.video.forEach(hub.store::delete);
        state().feed.remove(p);
        hub.dirty = true;
    }

    void like(Session s, JsonObject m) {
        Long id = Json.whole(m, "id");
        if (id == null) {
            feedError(s, "bad_post", null);
            return;
        }
        if (hub.over("like", s.key, LIKES_PER_HOUR, HOUR)) {
            feedError(s, "slow_down", null);
            return;
        }
        State.Post p = seen(s, id);
        if (p == null) {
            hub.send(s, gone(id));
            return;
        }
        boolean on = Json.is(m, "on");
        if (on) p.likes.add(s.key);
        else p.likes.remove(s.key);
        hub.dirty = true;
        JsonObject o = Json.obj("feed_like");
        o.addProperty("id", id);
        o.addProperty("likes", p.likes.size());
        o.addProperty("liked", on);
        hub.send(s, o);
    }

    /** One's own post, or any of them for the owner. */
    void deletePost(Session s, JsonObject m) {
        Long id = Json.whole(m, "id");
        if (id == null) {
            feedError(s, "bad_post", null);
            return;
        }
        State.Post p = post(id);
        if (p == null) {
            hub.send(s, gone(id));
            return;
        }
        if (!Json.key(p.nick).equals(s.key) && !hub.isOwner(s)) {
            feedError(s, "not_yours", null);
            return;
        }
        remove(p);
        for (Session x : hub.sessions()) hub.send(x, gone(id));
    }

    private void sendComments(Session s, State.Post p) {
        JsonArray list = new JsonArray();
        for (State.Comment c : p.comments) {
            if (hub.apart(s.nick, c.nick)) continue;
            JsonObject o = new JsonObject();
            o.addProperty("id", c.id);
            o.addProperty("from", c.nick);
            o.addProperty("text", c.text);
            o.addProperty("ts", c.ts);
            list.add(o);
        }
        JsonObject o = Json.obj("feed_comments");
        o.addProperty("id", p.id);
        o.add("list", list);
        hub.send(s, o);
    }

    void comments(Session s, JsonObject m) {
        State.Post p = seen(s, Json.whole(m, "id"));
        if (p == null) hub.send(s, gone(Json.whole(m, "id")));
        else sendComments(s, p);
    }

    void comment(Session s, JsonObject m) {
        State.Post p = seen(s, Json.whole(m, "id"));
        if (p == null) {
            hub.send(s, gone(Json.whole(m, "id")));
            return;
        }
        String text = Json.oneLine(Json.str(m, "text"), COMMENT_TEXT);
        if (text.isEmpty()) {
            feedError(s, "bad_post", null);
            return;
        }
        if (hub.over("comment", s.key, COMMENTS_PER_HOUR, HOUR)) {
            feedError(s, "comment_limit", null);
            return;
        }
        State.Comment c = new State.Comment();
        c.id = hub.nextId();
        c.ts = hub.now();
        c.nick = s.nick;
        c.text = text;
        p.comments.add(c);
        while (p.comments.size() > COMMENTS_PER_POST) p.comments.removeFirst();
        sendComments(s, p);
    }

    /** One's own comment, any under one's own post, or any at all for the owner. */
    void deleteComment(Session s, JsonObject m) {
        Long id = Json.whole(m, "id");
        if (id == null) return;
        for (State.Post p : state().feed) {
            for (State.Comment c : p.comments) {
                if (c.id != id) continue;
                if (!Json.key(c.nick).equals(s.key) && !Json.key(p.nick).equals(s.key) && !hub.isOwner(s)) {
                    feedError(s, "not_yours", null);
                    return;
                }
                p.comments.remove(c);
                hub.dirty = true;
                sendComments(s, p);
                return;
            }
        }
    }

    /** The photo of a post or a story, or a part of a post's video. */
    void media(Session s, JsonObject m) {
        String id = Json.cut(Json.str(m, "id", ""), 64);
        String blob = null;
        Matcher video = VIDEO_ID.matcher(id), story = STORY_ID.matcher(id);
        if (video.matches()) {
            State.Post p = seen(s, Long.parseLong(video.group(1)));
            int part = Integer.parseInt(video.group(2));
            if (p != null && part < p.video.size()) blob = p.video.get(part);
        } else if (story.matches()) {
            State.Story x = story(Long.parseLong(story.group(1)));
            if (x != null && sees(s, x)) blob = x.blob;
        } else {
            String name = id.substring(2);
            for (State.Post p : state().feed) {
                if (name.equals(p.photo) && !hub.apart(s.nick, p.nick)) blob = p.photo;
            }
        }
        byte[] bytes = blob == null ? null : hub.store.get(blob);
        JsonObject o = Json.obj("media");
        o.addProperty("id", id);
        if (bytes != null) o.addProperty("data", Json.base64(bytes));
        hub.send(s, o);
    }

    // ---- stories ----

    private State.Story story(long id) {
        for (State.Story x : state().stories) if (x.id == id) return x;
        return null;
    }

    private boolean sees(Session s, State.Story x) {
        if (x.ts <= hub.now() - DAY || hub.apart(s.nick, x.nick)) return false;
        return Json.key(x.nick).equals(s.key) || x.to.containsKey(s.key);
    }

    JsonObject stories(Session s) {
        JsonArray list = new JsonArray();
        for (State.Story x : state().stories) {
            if (!sees(s, x) || list.size() >= 200) continue;
            boolean mine = Json.key(x.nick).equals(s.key);
            JsonObject o = new JsonObject();
            o.addProperty("id", x.id);
            o.addProperty("from", x.nick);
            o.addProperty("w", x.w);
            o.addProperty("h", x.h);
            o.addProperty("ts", x.ts);
            o.addProperty("seen", x.to.getOrDefault(s.key, false));
            o.addProperty("views", mine ? x.to.values().stream().filter(v -> v).count() : 0);
            list.add(o);
        }
        JsonObject o = Json.obj("stories");
        o.add("list", list);
        return o;
    }

    private void dropStory(State.Story x) {
        hub.store.delete(x.blob);
        state().stories.remove(x);
        hub.dirty = true;
    }

    private void tidyStories() {
        long old = hub.now() - DAY;
        for (State.Story x : List.copyOf(state().stories)) if (x.ts <= old) dropStory(x);
        while (state().stories.size() > STORIES_ALL) dropStory(state().stories.getFirst());
    }

    /** Friends named by a phone: lower case, no doubles, not oneself. */
    private static List<String> audience(Session s, JsonObject m) {
        return Json.nicks(m, "to").stream().map(Json::key).filter(n -> !n.equals(s.key)).distinct().limit(AUDIENCE).toList();
    }

    void postStory(Session s, JsonObject m) {
        byte[] bytes = Json.base64(Json.str(m, "data"));
        if (bytes == null || bytes.length > Chats.MAX_MEDIA || !Json.jpeg(bytes)) {
            hub.send(s, Json.of("story_error", "bad_photo"));
            return;
        }
        tidyStories();
        if (state().stories.stream().filter(x -> Json.key(x.nick).equals(s.key)).count() >= STORIES_PER_NICK) {
            hub.send(s, Json.of("story_error", "limit"));
            return;
        }
        State.Story x = new State.Story();
        x.blob = hub.store.put(bytes);
        if (x.blob == null) {
            hub.send(s, Json.of("story_error", "bad_photo"));
            return;
        }
        x.id = hub.nextId();
        x.ts = hub.now();
        x.nick = s.nick;
        x.w = Json.within(m, "w", 1, 4096, 0);
        x.h = Json.within(m, "h", 1, 4096, 0);
        for (String friend : audience(s, m)) x.to.put(friend, false);
        state().stories.add(x);
        tidyStories();
        hub.send(s, stories(s));
    }

    void deleteStory(Session s, JsonObject m) {
        Long id = Json.whole(m, "id");
        State.Story x = id == null ? null : story(id);
        if (x != null && Json.key(x.nick).equals(s.key)) dropStory(x);
        tidyStories();
        hub.send(s, stories(s));
    }

    void seeStory(Session s, JsonObject m) {
        tidyStories();
        Long id = Json.whole(m, "id");
        State.Story x = id == null ? null : story(id);
        if (x != null && x.to.containsKey(s.key)) {
            x.to.put(s.key, true);
            hub.dirty = true;
        }
    }

    // ---- ideas ----

    private static JsonObject ideaJson(State.Idea x, boolean who) {
        JsonObject o = new JsonObject();
        o.addProperty("id", x.id);
        o.addProperty("text", x.text);
        o.addProperty("status", x.status);
        o.addProperty("reply", x.reply);
        o.addProperty("ts", x.ts);
        if (who) o.addProperty("nick", x.nick);
        return o;
    }

    /** The player's own ideas; an owner gets everyone's, with who wrote each. */
    JsonObject ideas(Session s) {
        boolean owner = hub.isOwner(s);
        JsonArray list = new JsonArray();
        state().ideas.stream()
                .filter(x -> !x.status.equals("deleted") && (owner || Json.key(x.nick).equals(s.key)))
                .sorted(Comparator.comparing((State.Idea x) -> !(owner && x.status.equals("new"))).thenComparing(x -> -x.id))
                .limit(owner ? 100 : 50)
                .forEach(x -> list.add(ideaJson(x, owner)));
        JsonObject o = Json.obj("ideas");
        if (owner) o.addProperty("all", true);
        o.add("ideas", list);
        return o;
    }

    void waitingIdeas(Session s) {
        long n = state().ideas.stream().filter(x -> x.status.equals("new") && !Json.key(x.nick).equals(s.key)).count();
        if (n == 0) return;
        JsonObject o = Json.obj("ideas_waiting");
        o.addProperty("n", n);
        hub.send(s, o);
    }

    private static JsonObject ideaFrame(String type, State.Idea x) {
        JsonObject o = Json.obj(type);
        o.add("idea", ideaJson(x, true));
        return o;
    }

    void idea(Session s, JsonObject m) {
        String text = Json.written(Json.str(m, "text"), MAX_IDEA + 1, true);
        if (text.length() < 5 || text.length() > MAX_IDEA) {
            hub.send(s, Json.error("idea_text"));
            return;
        }
        if (hub.over("idea", s.key, IDEAS_PER_DAY, DAY)) {
            hub.send(s, Json.error("idea_limit"));
            return;
        }
        State.Idea x = new State.Idea();
        x.id = hub.nextId();
        x.ts = hub.now();
        x.nick = s.nick;
        x.text = text;
        state().ideas.add(x);
        while (state().ideas.size() > IDEAS_KEPT) state().ideas.removeFirst();
        hub.send(s, ideaFrame("idea_ok", x));
        for (Session o : hub.sessions()) if (o != s && hub.isOwner(o)) hub.send(o, ideaFrame("idea_new", x));
    }

    void replyIdea(Session s, JsonObject m) {
        if (!hub.isOwner(s)) {
            hub.send(s, Json.error("not_seller"));
            return;
        }
        Long id = Json.whole(m, "id");
        for (State.Idea x : state().ideas) {
            if (id == null || x.id != id || x.status.equals("deleted")) continue;
            String status = Json.str(m, "status", "");
            if (IDEA_STATUSES.contains(status)) x.status = status;
            x.reply = Json.written(Json.str(m, "reply"), MAX_IDEA, true);
            hub.dirty = true;
            hub.sendTo(x.nick, ideaFrame("idea_update", x));
        }
        hub.send(s, ideas(s));
    }

    void deleteIdea(Session s, JsonObject m) {
        Long id = Json.whole(m, "id");
        for (State.Idea x : state().ideas) {
            if (id != null && x.id == id && Json.key(x.nick).equals(s.key)) {
                x.status = "deleted";
                hub.dirty = true;
            }
        }
        hub.send(s, ideas(s));
    }

    // ---- scores ----

    void scores(Session s, JsonObject m) {
        String game = Json.str(m, "game");
        if (game == null || !SCORE_GAMES.contains(game)) {
            hub.send(s, Json.error("bad_game"));
            return;
        }
        Map<String, State.Score> table = state().scores.computeIfAbsent(game, k -> new LinkedHashMap<>());
        int score = Json.within(m, "score", 1, MAX_SCORE, 0);
        State.Score best = table.get(s.key);
        if (score > 0 && (best == null || score > best.score)) {
            State.Score x = new State.Score();
            x.nick = s.nick;
            x.score = score;
            x.ts = hub.now();
            table.put(s.key, x);
            hub.dirty = true;
        }
        Comparator<State.Score> order = Comparator.comparingInt((State.Score x) -> -x.score).thenComparingLong(x -> x.ts);
        if (table.size() > SCORES_KEPT) {
            table.values().stream().sorted(order).skip(SCORES_KEPT).toList().forEach(x -> table.remove(Json.key(x.nick)));
        }
        JsonArray list = new JsonArray();
        table.values().stream().sorted(order).filter(x -> !hub.apart(s.nick, x.nick)).limit(20).forEach(x -> {
            JsonObject o = new JsonObject();
            o.addProperty("nick", x.nick);
            o.addProperty("score", x.score);
            list.add(o);
        });
        JsonObject o = Json.obj("scores");
        o.addProperty("game", game);
        o.add("list", list);
        hub.send(s, o);
    }

    // ---- health ----

    void health(Session s, JsonObject m) {
        List<String> friends = audience(s, m);
        hub.dirty = true;
        if (Json.is(m, "share") && !friends.isEmpty()) {
            State.Health h = new State.Health();
            h.nick = s.nick;
            h.steps = Json.within(m, "steps", 0, 1_000_000_000, 0);
            h.mined = Json.within(m, "mined", 0, 1_000_000_000, 0);
            h.deaths = Json.within(m, "deaths", 0, 1_000_000_000, 0);
            h.ts = hub.now();
            h.to.addAll(friends);
            state().health.put(s.key, h);
        } else {
            state().health.remove(s.key);
        }
        JsonArray list = new JsonArray();
        long old = hub.now() - 8 * DAY;
        for (State.Health h : state().health.values()) {
            if (list.size() >= 100 || h.ts <= old || !h.to.contains(s.key) || hub.apart(s.nick, h.nick)) continue;
            JsonObject o = new JsonObject();
            o.addProperty("nick", h.nick);
            o.addProperty("steps", h.steps);
            o.addProperty("mined", h.mined);
            o.addProperty("deaths", h.deaths);
            list.add(o);
        }
        JsonObject o = Json.obj("health_top");
        o.add("list", list);
        hub.send(s, o);
    }

    /** A name that now belongs to someone else: what the old one wrote or was shown goes. */
    void forget(String key) {
        for (State.Post p : List.copyOf(state().feed)) {
            if (Json.key(p.nick).equals(key)) remove(p);
            p.likes.remove(key);
            p.comments.removeIf(c -> Json.key(c.nick).equals(key));
        }
        for (State.Story x : List.copyOf(state().stories)) {
            if (Json.key(x.nick).equals(key)) dropStory(x);
            x.to.remove(key);
        }
        state().ideas.removeIf(x -> Json.key(x.nick).equals(key));
        state().health.remove(key);
        state().health.values().forEach(h -> h.to.remove(key));
        state().scores.values().forEach(t -> t.remove(key));
        state().skinLikes.values().forEach(t -> t.remove(key));
        state().reviews.removeIf(r -> Json.key(r.nick).equals(key));
    }
}
