/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.comment;

import androidx.annotation.Nullable;

import java.text.Normalizer;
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
        if (words == null || empty() || invalid()) return false;
        if (!byName) {
            return pattern != null ? find(pattern, plain(cut(words))) : CommentFinder.fold(words).contains(needle);
        }
        String name = username(words);
        if (name.isEmpty()) return false;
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

    /**
     * The username of the account that wrote a comment, read from its row's words: Instagram puts the name
     * first, on a line of its own or ahead of the comment and the time. Empty when the first word isn't one
     * a username could be.
     */
    static String username(@Nullable String words) {
        if (words == null) return "";
        for (String line : words.split("\n")) {
            String first = line.trim();
            if (first.isEmpty()) continue;
            int space = 0;
            while (space < first.length() && !Character.isWhitespace(first.charAt(space))) space++;
            String name = CommentFinder.fold(first.substring(0, space));
            if (name.startsWith("@")) name = name.substring(1);
            return USERNAME.matcher(name).matches() ? name : "";
        }
        return "";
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
