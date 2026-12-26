package dev.vlads.uphone.server.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Everything that is kept, written to state.json as it stands. Nicks used as keys are lower case. Pictures and other
 * bytes are blobs in files of their own, named here.
 */
final class State {
    long nextId = 1;
    Map<String, User> users = new LinkedHashMap<>();
    Map<String, Chat> chats = new LinkedHashMap<>();
    Map<String, Media> media = new LinkedHashMap<>();
    List<Post> feed = new ArrayList<>();
    List<Story> stories = new ArrayList<>();
    List<Idea> ideas = new ArrayList<>();
    Map<String, Health> health = new HashMap<>();
    /** Game to nick to their best. */
    Map<String, Map<String, Score>> scores = new HashMap<>();
    Map<String, Set<String>> skinLikes = new HashMap<>();
    Map<String, SkinCode> skinCodes = new LinkedHashMap<>();
    List<Review> reviews = new ArrayList<>();
    String skinOrders = "";
    int skinQueue = -1;
    Map<String, Model> models = new LinkedHashMap<>();
    /** What is counted over an hour or a day: "kind:nick" to the times it was done. */
    Map<String, List<Long>> log = new HashMap<>();

    static final class User {
        String nick, uuid, number;
        Picture avatar, cover;
        Set<String> blocks = new LinkedHashSet<>();
    }

    static final class Picture {
        String blob;
        long v;
    }

    static final class Chat {
        String id, kind, name, owner;
        long created, lastTs;
        /** Nick (lower case) to the member. */
        Map<String, Member> members = new LinkedHashMap<>();
        List<Message> msgs = new ArrayList<>();
        Picture pic;
    }

    static final class Member {
        String nick;
        long read;
    }

    static final class Message {
        long id, ts;
        String from, text;
        MediaRef media;
    }

    static final class MediaRef {
        String kind, id;
        int w, h, ms;
    }

    static final class Media {
        String chat, sender;
        long ts;
        int size;
    }

    static final class Post {
        long id, ts;
        String nick, text, photo;
        int w, h;
        /** The parts of its video, as blobs; empty for a photo. */
        List<String> video = new ArrayList<>();
        Set<String> likes = new LinkedHashSet<>();
        List<Comment> comments = new ArrayList<>();
    }

    static final class Comment {
        long id, ts;
        String nick, text;
    }

    static final class Story {
        long id, ts;
        String nick, blob;
        int w, h;
        /** Nick (lower case) of who may see it, to whether they have. */
        Map<String, Boolean> to = new LinkedHashMap<>();
    }

    static final class Idea {
        long id, ts;
        String nick, text, status = "new", reply = "";
    }

    static final class Health {
        String nick;
        long steps, mined, deaths, ts;
        Set<String> to = new LinkedHashSet<>();
    }

    static final class Score {
        String nick;
        int score;
        long ts;
    }

    static final class SkinCode {
        String work;
        long ts;
    }

    static final class Review {
        long id, ts;
        String work, nick, text;
    }

    static final class Model {
        String id, name, by;
        long ts;
        int size;
    }
}
