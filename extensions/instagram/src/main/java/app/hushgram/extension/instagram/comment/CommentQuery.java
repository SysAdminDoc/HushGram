/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import androidx.annotation.Nullable;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.hushgram.extension.instagram.reels.CaptionWordPatterns;

/**
 * What Search comments looks for (#1292): the words typed in, matched against a comment row's words or,
 * with Username on, against the name of the account that wrote it. With Regex on, what's typed is a
 * regular expression; with Exact name on too, a name has to match all of it, not just hold it.
 *
 * <p>A pattern is bounded before it runs, the way Blocked words as regular expressions bounds one
 * ({@link CaptionWordPatterns#compile}): one that's too long, could keep the matcher busy or isn't a
 * pattern Android takes is {@link #invalid}, and finds nothing. Only the first
 * {@link CaptionWordPatterns#LONGEST_TEXT} characters of a comment go through a pattern, and a matcher
 * that runs out of stack counts as no match. Case and accents never matter.
 */
final class CommentQuery {
    /** An Instagram username: letters, digits, dots and underscores, at most 30 of them. */
    private static final Pattern USERNAME = Pattern.compile("[a-z0-9._]{1,30}");
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    /** Invisible marks such as the direction isolates Instagram wraps names in. */
    private static final Pattern FORMAT = Pattern.compile("\\p{Cf}+");
    /** What a username can't hold, which splits a description into the words a name could be. */
    private static final Pattern NOT_NAME = Pattern.compile("[^a-z0-9._]+");
    /** How long ago a comment was made, the way its row shows it: 3h, 35m, 2d, 35 min, 3 Std. */
    private static final Pattern AGO = Pattern.compile("\\p{Nd}+\\p{L}{0,4}\\.?");

    static final CommentQuery NONE = new CommentQuery("", null, false, false, false);

    /** What's typed, folded for a plain match; empty for no search. */
    final String needle;
    /** The compiled pattern, with Regex on and a pattern that passed the bounds. */
    @Nullable final Pattern pattern;
    final boolean regex;
    final boolean byName;
    final boolean wholeName;

    private CommentQuery(String needle, @Nullable Pattern pattern, boolean regex, boolean byName, boolean wholeName) {
        this.needle = needle;
        this.pattern = pattern;
        this.regex = regex;
        this.byName = byName;
        this.wholeName = wholeName;
    }

    /** A search for [typed] with the box's three options, which are only read when there's something typed. */
    static CommentQuery of(@Nullable CharSequence typed, boolean regex, boolean byName, boolean wholeName) {
        String text = typed == null ? "" : typed.toString().trim();
        // A username never holds an @, so a name typed with one is looked for without it.
        if (byName && text.startsWith("@")) text = text.substring(1).trim();
        if (text.isEmpty()) return NONE;
        if (!regex) return new CommentQuery(CommentFinder.fold(text), null, false, byName, wholeName);
        return new CommentQuery(text, CaptionWordPatterns.compile(plain(text)), true, byName, wholeName);
    }

    /** Nothing typed. */
    boolean empty() {
        return needle.isEmpty();
    }

    /** A pattern that can't be used: too long, one that could stall, or one Android refuses. */
    boolean invalid() {
        return regex && !needle.isEmpty() && pattern == null;
    }

    /** Whether a row whose words are [words], as {@link CommentFinder#text} reads them, is a match. */
    boolean matches(@Nullable String words) {
        return matches(words, null);
    }

    /**
     * Whether a row whose words are [words] is a match, with [described] the descriptions its views
     * carry ({@link CommentFinder#descriptions}), which a name search reads the writer's name against.
     */
    boolean matches(@Nullable String words, @Nullable String described) {
        if (words == null || empty() || invalid()) return false;
        if (!byName) {
            return pattern != null ? find(pattern, plain(cut(words))) : CommentFinder.fold(words).contains(needle);
        }
        return matchesName(username(words, described));
    }

    /** Whether [name], the writer of a comment as {@link CommentFinder#writer} reads it, matches a name search. */
    boolean matchesName(@Nullable String name) {
        if (name == null || name.isEmpty() || empty() || invalid()) return false;
        if (pattern != null) {
            try {
                Matcher matcher = pattern.matcher(name);
                return wholeName ? matcher.matches() : matcher.find();
            } catch (StackOverflowError deep) {
                return false;
            }
        }
        return wholeName ? name.equals(needle) : name.contains(needle);
    }

    /** The username of the account that wrote a comment, read from its row's words alone, as {@link #username(String, String)} does. */
    static String username(@Nullable String words) {
        return username(words, null);
    }

    /**
     * The username of the account that wrote a comment, read from its row's words: the first word of
     * a line, the line Instagram draws the name on. 460 draws how long ago the comment was made ahead
     * of the name, wraps the name in invisible direction marks and may list the picture's description
     * ("View [name]'s story") with the words, so the first line alone isn't the name. A line whose
     * first word [described], the descriptions on the row's views, names too is the name. Without one,
     * it's the first line that isn't a time like 3h or one of those descriptions, and empty when that
     * line's first word isn't one a username could be.
     */
    static String username(@Nullable String words, @Nullable String described) {
        return read(words, described, false);
    }

    /** The name {@link #username(String, String)} reads only when a line's first word is one [described] names too, else empty. */
    static String confirmed(@Nullable String words, @Nullable String described) {
        return read(words, described, true);
    }

    /**
     * The username [text] holds and nothing else, without invisible marks, case or the spaces around
     * it, or empty when it holds anything a username can't: "@name" or "#tag" isn't one.
     */
    static String nameIn(@Nullable CharSequence text) {
        if (text == null) return "";
        String name = folded(text.toString());
        return USERNAME.matcher(name).matches() ? name : "";
    }

    private static String read(@Nullable String words, @Nullable String described, boolean confirmedOnly) {
        if (words == null) return "";
        List<String> descriptions = new ArrayList<>();
        Set<String> named = new HashSet<>();
        if (described != null) {
            for (String line : described.split("\n")) {
                String said = folded(line);
                if (said.isEmpty()) continue;
                descriptions.add(said);
                for (String word : NOT_NAME.split(said)) {
                    String name = trimDots(word);
                    if (!name.isEmpty()) named.add(name);
                }
            }
        }
        String fallback = null;
        for (String line : words.split("\n")) {
            String plain = folded(line);
            if (plain.isEmpty() || descriptions.contains(plain)) continue;
            int space = 0;
            while (space < plain.length() && !Character.isWhitespace(plain.charAt(space))) space++;
            String name = plain.substring(0, space);
            if (name.startsWith("@")) name = name.substring(1);
            boolean shaped = USERNAME.matcher(name).matches();
            if (shaped && named.contains(trimDots(name))) return name;
            if (fallback == null && !AGO.matcher(name).matches()) fallback = shaped ? name : "";
        }
        return fallback == null || confirmedOnly ? "" : fallback;
    }

    /** [line] trimmed, folded and without invisible marks. */
    private static String folded(String line) {
        return CommentFinder.fold(FORMAT.matcher(line).replaceAll(""));
    }

    private static String trimDots(String word) {
        int end = word.length();
        while (end > 0 && word.charAt(end - 1) == '.') end--;
        return word.substring(0, end);
    }

    private static boolean find(Pattern pattern, String text) {
        try {
            return pattern.matcher(text).find();
        } catch (StackOverflowError deep) {
            return false;
        }
    }

    /** [text] without accents, case kept, so a pattern written with or without them reads the same text. */
    private static String plain(String text) {
        return MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("");
    }

    private static String cut(String text) {
        return text.length() > CaptionWordPatterns.LONGEST_TEXT ? text.substring(0, CaptionWordPatterns.LONGEST_TEXT) : text;
    }
}
