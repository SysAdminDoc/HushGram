/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Taken from Hushfacebook's scripts/DexDiff.java
 * (https://github.com/SysAdminDoc/Hushfacebook, commit 3a47363954eea853357e71e7cf3951a5ee984cee).
 * GPL-3.0-only. Modified for HushGram (Instagram), 2026.
 */

import com.android.tools.smali.dexlib2.AccessFlags;
import com.android.tools.smali.dexlib2.DexFileFactory;
import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.DexFile;
import com.android.tools.smali.dexlib2.iface.ExceptionHandler;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.MethodImplementation;
import com.android.tools.smali.dexlib2.iface.MultiDexContainer;
import com.android.tools.smali.dexlib2.iface.TryBlock;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.SwitchElement;
import com.android.tools.smali.dexlib2.iface.instruction.SwitchPayload;
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.formats.ArrayPayload;
import com.android.tools.smali.dexlib2.iface.reference.FieldReference;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import com.android.tools.smali.dexlib2.iface.reference.Reference;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import com.android.tools.smali.dexlib2.iface.reference.TypeReference;

import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Names every method a patched APK does not share with the clean one it was built from, and prints
 * the register evidence for each: how many registers the method declares, and every instruction the
 * two bodies do not have in common.
 *
 * <p>The point of it is the last line of the report. A patch that writes into a register the method
 * never declared assembles happily and only fails when a device verifies the class, so every
 * instruction that was not in the clean body is checked against the register count of the method it
 * landed in. Methods the patch adds outright, which is where a hand-written bridge lives and where
 * the registers are chosen rather than inherited, are checked the same way: every one of them, the
 * helpers a patch adds to one of Instagram's own classes as well as the extension's. Every
 * instruction of every changed and added method is also held to its method's count in the structural
 * pass, the upper half of each wide value it reads or writes included, and one out of range is a
 * finding there rather than a register the later checks step over.
 *
 * <p>Three things this deliberately does not leave to chance:
 *
 * <ul>
 *   <li>A wide instruction names one register and occupies two, so a destination that sets a wide
 *       register counts as reaching one higher than it names. Missing that would let a
 *       {@code const-wide} one short of the ceiling read as safe.
 *   <li>The highest register travels with the rendered line rather than being read back out of the
 *       text, because this app has string constants that look like register names ({@code v4190},
 *       {@code v20200906}) and parsing the text flags five of them.
 *   <li>Absence of evidence is a failure, not a pass. A run that finds no changed methods, or no
 *       added methods of the extension's own, is comparing the wrong pair of files and says so
 *       instead of reporting nothing wrong.
 * </ul>
 *
 * <p>Branch targets and try-block ranges are part of a body's identity here, so a change that only
 * moves a jump or widens an exception range still shows up as a changed method.
 *
 * <p>Every changed and added method is also held to the structural rules that came out of crash
 * reports on patched Facebook builds (FroggoMorphePatches issues 3, 16 and 21), where this check
 * started (Hushfacebook): a branch or switch case that lands inside an instruction ("target dex pc
 * is not at instruction start"), an invoke whose registers don't match what the callee takes, a
 * parameter register read as the wrong kind (the static and wide off-by-one), a register the body
 * wrote at the wrong width (a narrow const left where a const-wide was, which an AMOLED sweep did
 * on Facebook 580), a move-result cut off from its invoke, and a try range or handler off an
 * instruction boundary. A contract file adds rules about the whole APK
 * (scripts/injected-mutation-contracts.txt): each guard a patch puts at the top of an Instagram
 * method comes first there and is made once, because two guards stacked on one hot method is what
 * broke Froggo's builds; a filter several of Instagram's methods pass a value through is called
 * once in each of them; the settings patch's hooks sit in the application's onCreate and the main
 * activity's onNewIntent; and no ShortcutManager call the settings patch sends to the extension is
 * left in Instagram's code. A start-call, next-call, sole-call, once-call or shared-call rule names
 * its method by the strings it loads, and a shape where strings alone don't tell it apart, and
 * exactly one of the app's methods may answer that: on Facebook 580 five methods held one string a
 * rule named, so a rule naming it alone passed a hook in any of them. A method that loads no string
 * at all, such as the send of Instagram's store of stories you've seen, is named by the strings its
 * class's methods load between them and its shape among them (class-holding), and exactly one may
 * answer that too. Where a sibling shares the method's shape, the rule can add a call the method
 * makes (calling): the story player's resume reads the clock and the stub beside it doesn't. The
 * device verifier stays the authority; these catch the known shapes without a phone.
 *
 * <p>Given scripts/injected-mutation-contracts.txt, DexDiff also reads every file of that name a
 * patch keeps in its own source folder under patches/src/main/kotlin, in path order, as if its
 * lines followed the main file's: a new patch's rules sit beside it, so two patches added side by
 * side don't both edit the main file. A rule written in two of the files stops the run. A contract
 * file of any other name, or outside a scripts folder, is read alone.
 *
 *   java -cp &lt;cli jar&gt; DexDiff.java &lt;cleanApk&gt; &lt;patchedApk&gt; &lt;reportFile&gt;
 *       &lt;removalAllowlist&gt; [&lt;contracts&gt; [&lt;signedBase&gt;]]
 */
public class DexDiff {

    /** Anything under here is the bundle's own code rather than the host's. */
    private static final String OWN = "Lapp/hushgram/";

    private static final class RemovalAllowlist {
        final Set<String> methods = new TreeSet<>();
        final Set<String> dexEntries = new TreeSet<>();
    }

    private static RemovalAllowlist readRemovalAllowlist(File file) throws Exception {
        if (!file.isFile()) throw new IllegalArgumentException("Removal allowlist not found: " + file);
        RemovalAllowlist allowlist = new RemovalAllowlist();
        int lineNumber = 0;
        for (String raw : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
            lineNumber++;
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            Set<String> target;
            String value;
            if (line.startsWith("method ")) {
                target = allowlist.methods;
                value = line.substring("method ".length()).trim();
            } else if (line.startsWith("dex ")) {
                target = allowlist.dexEntries;
                value = line.substring("dex ".length()).trim();
            } else {
                throw new IllegalArgumentException("Invalid removal allowlist line " + lineNumber
                        + ": expected method or dex");
            }
            if (value.isEmpty() || !target.add(value)) {
                throw new IllegalArgumentException("Invalid removal allowlist line " + lineNumber
                        + ": value is empty or duplicated");
            }
        }
        return allowlist;
    }

    /**
     * One rule about the whole APK.
     *
     * <ul>
     *   <li>"single-call &lt;method reference&gt; in &lt;caller method name&gt;": exactly one call
     *       site, there.
     *   <li>"first-call &lt;method reference&gt; on &lt;class&gt;": the method calls a method of
     *       &lt;class&gt; that takes no arguments before its first return or throw. A stub the
     *       patch filled does; one still answering its marker doesn't.
     *   <li>"first-call &lt;method reference&gt; on-type-named &lt;GraphQL type&gt;": the same, where
     *       the class is the one whose {@code getTypeName()} answers &lt;GraphQL type&gt; as a
     *       literal. For an accessor on a class Redex renames, which no contract can name, and
     *       exactly one class may answer the type.
     *   <li>"first-call &lt;method reference&gt; outside &lt;class prefix&gt;": the method calls a
     *       method of a class whose type doesn't start with &lt;class prefix&gt;, whatever it takes,
     *       before its first return or throw. For a stub the patch fills with a call to a method it
     *       found by what the method does, whose class is a Redex name and no model answering a type
     *       name. A stub still answering its marker makes no call, and one whose only call stays in
     *       the extension doesn't leave it.
     *   <li>"start-call &lt;method reference&gt; [in [static|instance] &lt;shape&gt;] holding
     *       &lt;string&gt; [&lt;string&gt; ...]": exactly one method outside the bundle's own code
     *       loads every one of the strings, a space in one written as \s and a backslash as \\, and has the shape, a
     *       descriptor such as {@code (Landroidx/fragment/app/FragmentActivity;*)V} where * stands
     *       for any run of characters, or inside a class name for any run within that name, so
     *       {@code (L*;)V} takes one object and nothing else. A string written as a field reference, such as
     *       {@code Lcom/example/Kind;->REPORT:Lcom/example/Kind;}, is held by a method that reads or
     *       writes that field, for a method that loads no string of its own. That method calls the method reference, with nothing before
     *       the call but plain instructions (no other call, branch, switch, return or throw), and
     *       no other method loading the strings calls it.
     *   <li>"no-call &lt;method reference&gt; outside &lt;class prefix&gt;": no class but those whose
     *       type starts with &lt;class prefix&gt; calls it. For a call the patch sends to the
     *       extension everywhere, where the extension makes the real one and a call left anywhere
     *       else would undo what the patch is for.
     *   <li>"next-call &lt;method reference&gt; after &lt;method reference&gt; [in [static|instance]
     *       &lt;shape&gt;] holding &lt;string&gt; [&lt;string&gt; ...]": exactly one method outside the
     *       bundle's own code loads every one of the strings and has the shape, as for start-call.
     *       That method calls the first method once, no other host method calls it, and the
     *       instruction just before the call calls the second method, on the same first register.
     *       For a hook sent in place of one call of a known pair, so it can't drift onto another
     *       view, another call or another method holding the same strings. The second method may
     *       carry a * as a calling clause's does, such as {@code LX/*;->*(I)V}, for a call Redex
     *       names differently from one build to the next.
     *   <li>"sole-call &lt;method reference&gt; replacing &lt;method reference&gt; [in [static|instance]
     *       &lt;shape&gt;] holding &lt;string&gt; [&lt;string&gt; ...]": exactly one method outside the
     *       bundle's own code loads every one of the strings and has the shape. It calls the first
     *       method once and the second not at all, no other host method calls the first, and that
     *       call reads the registers, in their order, that the clean build's one call to the
     *       second method there read. For a hook that takes one call's place: left out or left
     *       beside the call it stands in for, the call it replaces still happens, and on other
     *       registers the hook gets the wrong values. With "sites each" it calls the first method
     *       once in place of each of the clean build's calls to the second there, one or more,
     *       each call reading what the one it stands in for read, in their order.
     *   <li>"once-call &lt;method reference&gt; [in [static|instance] &lt;shape&gt;] holding &lt;string&gt;
     *       [&lt;string&gt; ...]": exactly one method outside the bundle's own code loads every one of
     *       the strings and has the shape, as for start-call. That method calls the method reference
     *       once, anywhere in its body, and no other host method calls it. For a hook that has to
     *       read what the method made first, so it can't come first, and follows no one call.
     *   <li>"retry-call &lt;method reference&gt;" with the same selection clauses: once-call's checks,
     *       plus the exact typed null-selection backedge before the pending key is claimed. The
     *       selected local reaches the native builder, and no branch bypasses selection.
     *   <li>"story-loop-call &lt;native method reference&gt;" with the same selection clauses:
     *       the finished-story guard invokes that exact method with invoke-direct/range on
     *       p0 and p1. The original handler keeps its own call to the same method. The handler
     *       takes the finished item as an Object (450, 451) or as the story item itself (452).
     *   <li>"shared-call &lt;method reference&gt; [in [static|instance] &lt;shape&gt;] holding &lt;string&gt;
     *       [&lt;string&gt; ...]": exactly one method outside the bundle's own code loads every one of
     *       the strings and has the shape, as for start-call. That method calls the method reference
     *       once, anywhere in its body, and no other method loading the strings calls it. Methods
     *       that don't load them may call it too. For a filter the patches put in more than one of
     *       the app's methods, each picked by a rule of its own, such as the one every link parser
     *       passes its link through: once-call would count the other parsers' calls against it.
     *   <li>A token after "holding" or "class-holding" may also be a literal, written
     *       {@code const:0x} and its value in hex (unsigned, 32 bits for a narrow constant and 64
     *       for a wide one), held by a method that loads it; a method reference, held by a method
     *       that calls it; or a field or method reference with Redex's class names written LX/*;,
     *       such as {@code LX/*;->*(LX/*;Z)V} (the member of such a class named *, so any name) or
     *       {@code LX/*;->A07:Ljava/util/List;} (the member's own name kept), held by a method
     *       that reads, writes or calls any member those match. For code Redex renames from one
     *       build to the next while its literals, types and the names it keeps stay.
     *   <li>"single-call" may name more than one caller method, joined by |, and a story-loop-call
     *       rule may write its native method's name as *, which keeps the class, parameters,
     *       return, registers and both call sites it is held to.     *   <li>Any of those five with "class-holding" in place of "holding": the strings are held by
     *       the method's class, its methods loading every one of them between them (a field
     *       reference by one reading or writing it), and the method is the one with the shape
     *       among the methods with code of every such class outside the bundle's own code. Exactly
     *       one may answer, and the kind's own checks follow as written. Where start-call and
     *       shared-call look for the hook in other methods loading the strings, they look in the
     *       methods that load them all themselves, so a sibling that loads none may make the same
     *       call. For a hook in a method that loads no string at all, as the patches put in the
     *       send of Instagram's store of stories you've seen and in both record methods of its
     *       batch of watched reels.
     *   <li>Any of those five with "calling [static|instance] &lt;method reference&gt;" after the
     *       shape, or in its place, and before "holding" or "class-holding": a method has the
     *       rule's shape only when it also makes a call whose method reference matches that one,
     *       a * in it standing for any run of characters, or inside a class name for any run
     *       within that name, as in a shape. "static" counts only an invoke-static, "instance"
     *       only any other invoke, and neither word any invoke. Everything else about the rule
     *       stays as written. For a method that shares its strings and its shape with a sibling
     *       that doesn't make the call, as the story player's resume does with a stub beside it,
     *       and the home tab's static method with a few others taking a session.
     *   <li>Any of those five with "lacking [static|instance] &lt;method reference&gt;" after the calling
     *       clause, or where that would go: a method has the rule's shape only when it makes no call
     *       matching that reference, written and matched as calling is. For a method whose twin makes
     *       every call it does and one more, as Accent color's second theme color read has the first
     *       one's resolver call and none of its Redex-named checks, and sits in a different class from
     *       one build to the next. A field reference there, Lclass;->name:type with * as in a shape,
     *       keeps out a method reading or writing a matching field instead ("static" counts only sget
     *       and sput), as 457's story layout has its sized check's twin, which also reads two flags.
     *   <li>A once-call or shared-call rule with "sites &lt;n&gt;" after its calling clause, or where
     *       that would go, and before "holding" or "class-holding": its method calls the method
     *       reference exactly n times, 2 or more, rather than once. For a filter the patch puts on
     *       each of several reads in one method, as Hide the home feed does on both helper reads in
     *       the read of Home's store. "sites returns" holds it to once right before each
     *       return-object instead, for a hook on a method's result whose count of returns differs
     *       between builds, or before each return-void of a void method, as the story progress
     *       bar's onDraw ends, or each return or return-wide of a method answering a primitive. A sole-call rule takes "sites each" in the same place, for a hook that
     *       stands in for a call a method makes once in some builds and on each of two branches in
     *       others, as the speed lock toast's show is in 455's 386113970.
     *   <li>Any of those five with "pooled" right before "holding" or "class-holding": a method
     *       also loads a string when it asks a static (int)String pool of shared strings for it, the
     *       number put in the call's one register by the instruction just before the invoke-static,
     *       or just before a goto landing on it, where branches share one ask (from 457).
     *       The pool's first switch case loading a string for a number decides which string it is,
     *       as the patches' classesLoadingString reads them. For a rule whose patch finds its method
     *       that way, since Redex pools a string in some builds of one version and not in others
     *       (385611395 and 385611400 ask a pool for the story link parser's type name, which 438
     *       loads itself). A rule without it counts literal loads only, so a pooled ask elsewhere
     *       can't give it a second method.
     *   <li>Where start-call and shared-call look for the hook in the other methods holding the
     *       strings, a method that another picking rule for the same method reference picks, as
     *       its one method of the rule's shape, isn't one of them. Two rules told apart only by
     *       their calling clause, as the two touch methods of the list ViewPager2 makes are, each
     *       hold their own method to the hook and leave the other's alone.
     *   <li>Any rule with "on &lt;versionCode&gt;[,&lt;versionCode&gt; ...]" in front of its kind holds only
     *       when the clean APK's manifest declares one of those version codes, and with "except" in
     *       its place only when it declares none of them. For a hook one build of a version puts in
     *       other places than the rest do, as 457's armeabi-v7a (386314340) inlines the clear mode
     *       handler's turn-off into its four callers, which take the hook in its place. A scoped line
     *       on an APK whose version code can't be read fails the run.
     * </ul>
     */
    /** A string as a rule line writes it: a backslash as two, then a space as \s. */
    static String escape(String s) {
        return s.replace("\\", "\\\\").replace(" ", "\\s");
    }

    /** The string a rule line wrote with {@link #escape}. A backslash before anything else stays as it is. */
    static String unescape(String written) {
        StringBuilder b = new StringBuilder(written.length());
        for (int i = 0; i < written.length(); i++) {
            char c = written.charAt(i);
            char next = i + 1 < written.length() ? written.charAt(i + 1) : 0;
            if (c == '\\' && next == 's') {
                b.append(' ');
                i++;
            } else if (c == '\\' && next == '\\') {
                b.append('\\');
                i++;
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    /** The kind a first-call rule that names its class by GraphQL type is read into. */
    private static final String TYPED_FIRST_CALL = "first-call-typed";
    /** The kind a first-call rule that asks only for a call leaving a class prefix is read into. */
    private static final String OUTSIDE_FIRST_CALL = "first-call-outside";

    private static final class Contract {
        final String kind;
        final String callee;
        final String target;
        /** For a next-call rule, the call that has to come just before; null for the others. */
        final String after;
        /** For a sole-call rule, the call the callee stands in for; null for the others. */
        final String replaced;
        /** start-call, next-call, sole-call, once-call and shared-call: the strings its method (or its class) loads, every one of them. */
        final List<String> strings;
        /** The same rules: whether its method is static, or null when the rule doesn't say. */
        final Boolean isStatic;
        /** The same rules: its method's descriptor, "*" for any run of characters, or null. */
        final String shape;
        /** The same rules: whether its strings are its method's class's, between all its methods, rather than its own. */
        final boolean byClass;
        /** The same rules: a call its method makes, a method reference with "*" as in a shape, or null. */
        final String call;
        /** The same rules: whether that call is an invoke-static, or null when the rule doesn't say. */
        final Boolean callStatic;
        /**
         * once-call and shared-call: how many times its method calls the callee, 1 unless the rule says
         * "sites", or {@link #SITES_RETURNS} for once right before each of its return instructions
         * (return-object, a void method's return-void, a primitive's return or return-wide).
         * sole-call: 1, or {@link #SITES_EACH} for once in place of each call the clean build makes there.
         */
        final int sites;
        /** The same rules: whether asking a string pool for one of its strings counts as loading it ("pooled"). */
        final boolean pooled;
        /** The same rules: a call its method must not make, written as [call] is, or null. */
        final String lack;
        /** The same rules: whether the call it must not make is an invoke-static, or null when the rule doesn't say. */
        final Boolean lackStatic;
        /** [call] as a regular expression, or null. */
        private final java.util.regex.Pattern callMatch;
        /** [lack] as a regular expression, or null. */
        private final java.util.regex.Pattern lackMatch;

        Contract(String kind, String callee, String target) {
            this(kind, callee, target, null, null, List.of(), null, null, false, null, null, null, null, 1, false);
        }

        Contract(String kind, String callee, String target, String after, String replaced, List<String> strings,
                Boolean isStatic, String shape, boolean byClass, String call, Boolean callStatic, String lack,
                Boolean lackStatic, int sites, boolean pooled) {
            this.kind = kind;
            this.callee = callee;
            this.target = target;
            this.after = after;
            this.replaced = replaced;
            this.strings = strings;
            this.isStatic = isStatic;
            this.shape = shape;
            this.byClass = byClass;
            this.call = call;
            this.callStatic = callStatic;
            this.lack = lack;
            this.lackStatic = lackStatic;
            this.sites = sites;
            this.pooled = pooled;
            this.callMatch = call == null ? null : java.util.regex.Pattern.compile(callPattern(call));
            this.lackMatch = lack == null ? null
                    : java.util.regex.Pattern.compile(isFieldReference(lack) ? fieldPattern(lack) : callPattern(lack));
        }

        /** Whether this rule picks its method by strings and a shape: start-call, next-call, sole-call, once-call and shared-call. */
        boolean picks() {
            return kind.equals("start-call") || kind.equals("next-call") || kind.equals("sole-call")
                    || kind.equals("once-call") || kind.equals("shared-call") || kind.equals("retry-call") || kind.equals("story-loop-call");
        }

        /** How a rule that picks its method reads in the contract file, from its kind on. */
        String rule() {
            StringBuilder b = new StringBuilder(kind).append(' ').append(callee);
            if (after != null) b.append(" after ").append(after);
            if (replaced != null) b.append(" replacing ").append(replaced);
            if (shape != null) {
                b.append(" in ");
                if (isStatic != null) b.append(isStatic ? "static " : "instance ");
                b.append(shape);
            }
            if (call != null) {
                b.append(" calling ");
                if (callStatic != null) b.append(callStatic ? "static " : "instance ");
                b.append(call);
            }
            if (lack != null) {
                b.append(" lacking ");
                if (lackStatic != null) b.append(lackStatic ? "static " : "instance ");
                b.append(lack);
            }
            if (sites == SITES_RETURNS) b.append(" sites returns");
            else if (sites == SITES_EACH) b.append(" sites each");
            else if (sites != 1) b.append(" sites ").append(sites);
            if (pooled) b.append(" pooled");
            List<String> written = new ArrayList<>();
            for (String s : strings) written.add(escape(s));
            return b.append(byClass ? " class-holding " : " holding ").append(String.join(" ", written)).toString();
        }

        /** Whether [m] has this rule's shape: its static flag, its descriptor and the call it makes. */
        boolean hasShape(Method m) {
            if (isStatic != null && AccessFlags.STATIC.isSet(m.getAccessFlags()) != isStatic) return false;
            if (shape != null) {
                StringBuilder descriptor = new StringBuilder("(");
                for (CharSequence p : m.getParameterTypes()) descriptor.append(p);
                descriptor.append(')').append(m.getReturnType());
                if (!descriptor.toString().matches(shapePattern(shape))) return false;
            }
            if (call != null && !makesCall(m, callMatch, callStatic)) return false;
            if (lack == null) return true;
            return isFieldReference(lack) ? !usesField(m, lackMatch, lackStatic) : !makesCall(m, lackMatch, lackStatic);
        }

        /** Whether [m] reads or writes a field, a static one when [wantStatic] says so, whose reference matches [match]. */
        private static boolean usesField(Method m, java.util.regex.Pattern match, Boolean wantStatic) {
            if (m.getImplementation() == null) return false;
            for (Instruction i : m.getImplementation().getInstructions()) {
                if (!(i instanceof ReferenceInstruction)) continue;
                Reference r = ((ReferenceInstruction) i).getReference();
                if (!(r instanceof FieldReference)) continue;
                if (wantStatic != null && STATIC_FIELD_OPCODES.contains(i.getOpcode()) != wantStatic) continue;
                if (match.matcher(r.toString()).matches()) return true;
            }
            return false;
        }

        /** Whether [m] makes an invoke of the kind [wantStatic] asks for whose method reference matches [match]. */
        private static boolean makesCall(Method m, java.util.regex.Pattern match, Boolean wantStatic) {
            if (m.getImplementation() == null) return false;
            for (Instruction i : m.getImplementation().getInstructions()) {
                if (!i.getOpcode().name.startsWith("invoke") || !(i instanceof ReferenceInstruction)) continue;
                Reference r = ((ReferenceInstruction) i).getReference();
                if (!(r instanceof MethodReference)) continue;
                boolean staticCall = i.getOpcode() == Opcode.INVOKE_STATIC || i.getOpcode() == Opcode.INVOKE_STATIC_RANGE;
                if (wantStatic != null && staticCall != wantStatic) continue;
                if (match.matcher(r.toString()).matches()) return true;
            }
            return false;
        }
    }

    /**
     * [shape] as a regular expression. A * inside a class name, after its L and before its ;, stands
     * for any run of characters but a ;, so it stays in that one name: (L*;)V takes one object. A *
     * anywhere else stands for any run at all. Outside a class name a descriptor's only letters are
     * the primitives and the L that starts one, so an L there always starts a name.
     */
    static String shapePattern(String shape) {
        StringBuilder pattern = new StringBuilder();
        StringBuilder literal = new StringBuilder();
        boolean inName = false;
        for (char c : shape.toCharArray()) {
            if (c == '*') {
                pattern.append(java.util.regex.Pattern.quote(literal.toString())).append(inName ? "[^;]*" : ".*");
                literal.setLength(0);
                continue;
            }
            literal.append(c);
            if (inName) inName = c != ';';
            else inName = c == 'L';
        }
        return pattern.append(java.util.regex.Pattern.quote(literal.toString())).toString();
    }

    /**
     * A calling clause's method reference, Lclass;->name(parameters)return, as a regular expression.
     * Its class and its descriptor read as a shape does, so a * inside a class name stays in that
     * name. A * in its method name stands for any run, which can't leave the name: a method
     * reference has one ( and the descriptor after it is matched as written.
     */
    static String callPattern(String reference) {
        int arrow = reference.indexOf("->");
        int open = reference.indexOf('(', arrow);
        String[] pieces = reference.substring(arrow + 2, open).split("\\*", -1);
        StringBuilder name = new StringBuilder();
        for (int k = 0; k < pieces.length; k++) {
            if (k > 0) name.append(".*");
            name.append(java.util.regex.Pattern.quote(pieces[k]));
        }
        return shapePattern(reference.substring(0, arrow)) + java.util.regex.Pattern.quote("->") + name
                + shapePattern(reference.substring(open));
    }

    /** The instructions that read or write a static field. */
    private static final java.util.Set<Opcode> STATIC_FIELD_OPCODES = java.util.EnumSet.of(
            Opcode.SGET, Opcode.SGET_WIDE, Opcode.SGET_OBJECT, Opcode.SGET_BOOLEAN, Opcode.SGET_BYTE, Opcode.SGET_CHAR,
            Opcode.SGET_SHORT, Opcode.SPUT, Opcode.SPUT_WIDE, Opcode.SPUT_OBJECT, Opcode.SPUT_BOOLEAN, Opcode.SPUT_BYTE,
            Opcode.SPUT_CHAR, Opcode.SPUT_SHORT);

    /**
     * A lacking clause's field reference, Lclass;->name:type, as a regular expression. Its class and
     * its type read as a shape does, and a * in its name stands for any run within the name.
     */
    static String fieldPattern(String reference) {
        int arrow = reference.indexOf("->");
        int colon = reference.indexOf(':', arrow + 2);
        String[] pieces = reference.substring(arrow + 2, colon).split("\\*", -1);
        StringBuilder name = new StringBuilder();
        for (int k = 0; k < pieces.length; k++) {
            if (k > 0) name.append("[^:]*");
            name.append(java.util.regex.Pattern.quote(pieces[k]));
        }
        return shapePattern(reference.substring(0, arrow)) + java.util.regex.Pattern.quote("->") + name
                + java.util.regex.Pattern.quote(":") + shapePattern(reference.substring(colon + 1));
    }

    /** Whether [written] reads as a field reference a lacking clause can name: a class, ->, a name, then :type. */
    private static boolean isFieldReference(String written) {
        int arrow = written.indexOf("->");
        int colon = arrow < 1 ? -1 : written.indexOf(':', arrow + 2);
        return colon > arrow + 2 && colon < written.length() - 1 && written.indexOf('(', arrow) < 0;
    }

    /** Whether [written] reads as a method reference a calling clause can name: a class, ->, a name, then (parameters)return. */
    private static boolean isCallReference(String written) {
        int arrow = written.indexOf("->");
        int open = arrow < 1 ? -1 : written.indexOf('(', arrow + 2);
        int close = open < 0 ? -1 : written.indexOf(')', open);
        return open > arrow + 2 && close > open && close < written.length() - 1;
    }

    /** How each rule that picks its method by strings and a shape is written, for the message a bad line gets. */
    private static final Map<String, String> PICKED_FORMS = Map.of(
            "start-call", "start-call <method reference>",
            "next-call", "next-call <method reference> after <method reference>",
            "sole-call", "sole-call <method reference> replacing <method reference>",
            "once-call", "once-call <method reference>",
            "retry-call", "retry-call <method reference>",
            "story-loop-call", "story-loop-call <native method reference>",
            "shared-call", "shared-call <method reference>");

    /**
     * A start-call, next-call, sole-call, once-call or shared-call line: its method reference, the next-call's
     * "after &lt;method reference&gt;" or the sole-call's "replacing &lt;method reference&gt;", then "[in
     * [static|instance] &lt;shape&gt;] [calling [static|instance] &lt;method reference&gt;] [sites
     * &lt;n&gt;] [pooled] holding &lt;string&gt; [&lt;string&gt; ...]", with "class-holding" in place of "holding"
     * for strings its method's class holds. Only once-call and shared-call take sites with n, 2 or
     * more, or returns; only sole-call takes "sites each". Null when it isn't one.
     */
    private static Contract readPicked(String[] parts) {
        String kind = parts[0];
        if (parts.length < 2 || !parts[1].contains("->")) return null;
        int at = 2;
        String after = null;
        String replaced = null;
        if (kind.equals("next-call") || kind.equals("sole-call")) {
            String word = kind.equals("next-call") ? "after" : "replacing";
            if (parts.length < 4 || !parts[2].equals(word) || !parts[3].contains("->")) return null;
            if (kind.equals("next-call")) after = parts[3];
            else replaced = parts[3];
            at = 4;
        }
        Boolean isStatic = null;
        String shape = null;
        if (at < parts.length && parts[at].equals("in")) {
            at++;
            if (at < parts.length && (parts[at].equals("static") || parts[at].equals("instance"))) {
                isStatic = parts[at].equals("static");
                at++;
            }
            if (at >= parts.length || !parts[at].startsWith("(") || parts[at].indexOf(')') < 1) return null;
            shape = parts[at++];
        }
        String call = null;
        Boolean callStatic = null;
        if (at < parts.length && parts[at].equals("calling")) {
            at++;
            if (at < parts.length && (parts[at].equals("static") || parts[at].equals("instance"))) {
                callStatic = parts[at].equals("static");
                at++;
            }
            if (at >= parts.length || !isCallReference(parts[at])) return null;
            call = parts[at++];
        }
        String lack = null;
        Boolean lackStatic = null;
        if (at < parts.length && parts[at].equals("lacking")) {
            at++;
            if (at < parts.length && (parts[at].equals("static") || parts[at].equals("instance"))) {
                lackStatic = parts[at].equals("static");
                at++;
            }
            if (at >= parts.length || !(isCallReference(parts[at]) || isFieldReference(parts[at]))) return null;
            lack = parts[at++];
        }
        int sites = 1;
        if (at < parts.length && parts[at].equals("sites")) {
            at++;
            if (kind.equals("sole-call")) {
                if (at >= parts.length || !parts[at].equals("each")) return null;
                sites = SITES_EACH;
                at++;
            } else if (!kind.equals("once-call") && !kind.equals("shared-call")) {
                return null;
            } else if (at < parts.length && parts[at].equals("returns")) {
                sites = SITES_RETURNS;
                at++;
            } else {
                if (at >= parts.length || !parts[at].matches("[2-9]|[1-9][0-9]")) return null;
                sites = Integer.parseInt(parts[at++]);
            }
        }
        boolean pooled = at < parts.length && parts[at].equals("pooled");
        if (pooled) at++;
        if (at >= parts.length || !(parts[at].equals("holding") || parts[at].equals("class-holding"))) return null;
        boolean byClass = parts[at].equals("class-holding");
        // The line is split on spaces, so a string holding one writes it as \s, and a backslash as \\.
        List<String> strings = new ArrayList<>();
        for (String s : Arrays.asList(parts).subList(at + 1, parts.length)) strings.add(unescape(s));
        if (strings.isEmpty() || new TreeSet<>(strings).size() != strings.size()) return null;
        return new Contract(kind, parts[1], String.join(" ", strings), after, replaced, strings, isStatic, shape, byClass,
                call, callStatic, lack, lackStatic, sites, pooled);
    }

    /**
     * The rules in [file] that hold for [clean]: every line, but a line scoped with "on" or "except"
     * only when [clean]'s version code is, or isn't, among the ones it names. Every line is read
     * either way, so a malformed scoped line fails on every build.
     */
    private static List<Contract> readContracts(File file, File clean) throws Exception {
        List<Contract> contracts = new ArrayList<>();
        if (file == null) return contracts;
        if (!file.isFile()) throw new IllegalArgumentException("Contract file not found: " + file);
        Integer build = null;
        boolean buildRead = false;
        // Each rule's text, spaces evened out, and where it was first written.
        Map<String, String> firstAt = new HashMap<>();
        Map<String, File> firstIn = new HashMap<>();
        List<File> files = contractFiles(file);
        for (File source : files) {
            String of = source == file ? "" : " of " + featurePath(file, source);
            int lineNumber = 0;
            for (String raw : Files.readAllLines(source.toPath(), StandardCharsets.UTF_8)) {
                lineNumber++;
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String where = lineNumber + of;
                String[] parts = line.split("\\s+");
                String rule = String.join(" ", parts);
                File earlier = firstIn.putIfAbsent(rule, source);
                if (earlier == null) {
                    firstAt.put(rule, where);
                } else if (earlier != source) {
                    throw new IllegalArgumentException("Contract line " + where + " repeats line " + firstAt.get(rule)
                            + ": a rule is written once, in one contract file");
                }
                Boolean applies = null;
                if (parts[0].equals("on") || parts[0].equals("except")) {
                    Set<Integer> codes = new TreeSet<>();
                    if (parts.length < 3) throw new IllegalArgumentException("Invalid contract line " + where + ": expected a rule after " + parts[0]);
                    for (String code : parts[1].split(",")) {
                        if (!code.matches("[1-9][0-9]*")) {
                            throw new IllegalArgumentException("Invalid contract line " + where + ": " + parts[0]
                                    + " takes version codes joined by commas, not " + parts[1]);
                        }
                        codes.add(Integer.parseInt(code));
                    }
                    if (!buildRead) {
                        build = versionCode(clean);
                        buildRead = true;
                    }
                    if (build == null) {
                        throw new IllegalArgumentException("Contract line " + where + " is scoped to version codes, and "
                                + clean + " has no version code to read");
                    }
                    applies = codes.contains(build) == parts[0].equals("on");
                    parts = Arrays.copyOfRange(parts, 2, parts.length);
                }
                int before = contracts.size();
                readContract(parts, where, contracts);
                if (Boolean.FALSE.equals(applies)) contracts.subList(before, contracts.size()).clear();
            }
        }
        return contracts;
    }

    /** The name of the main contract file in scripts/, and of each one a patch keeps beside its source. */
    static final String CONTRACT_FILE_NAME = "injected-mutation-contracts.txt";

    /**
     * [file], then, when it is scripts/injected-mutation-contracts.txt, every file of that name under
     * patches/src/main/kotlin of the repository it sits in, sorted by their paths from there. Any other
     * contract file, such as the fixture's contracts.txt, comes alone.
     */
    static List<File> contractFiles(File file) throws java.io.IOException {
        List<File> files = new ArrayList<>();
        files.add(file);
        File folder = file.getAbsoluteFile().getParentFile();
        if (!file.getName().equals(CONTRACT_FILE_NAME) || folder == null || !folder.getName().equals("scripts")
                || folder.getParentFile() == null) {
            return files;
        }
        Path root = folder.getParentFile().toPath();
        Path features = root.resolve("patches").resolve("src").resolve("main").resolve("kotlin");
        if (!Files.isDirectory(features)) return files;
        TreeMap<String, File> sorted = new TreeMap<>();
        try (java.util.stream.Stream<Path> walk = Files.walk(features)) {
            walk.filter(p -> p.getFileName().toString().equals(CONTRACT_FILE_NAME) && Files.isRegularFile(p))
                    .forEach(p -> sorted.put(root.relativize(p).toString().replace(File.separatorChar, '/'), p.toFile()));
        }
        files.addAll(sorted.values());
        return files;
    }

    /** [feature]'s path from the repository [main] (scripts/injected-mutation-contracts.txt) is in. */
    private static String featurePath(File main, File feature) {
        Path root = main.getAbsoluteFile().getParentFile().getParentFile().toPath();
        return root.relativize(feature.getAbsoluteFile().toPath()).toString().replace(File.separatorChar, '/');
    }

    /**
     * The version code [apk]'s binary AndroidManifest.xml declares: the attribute of its first
     * element, the manifest, whose resource id is android:versionCode's, read as an int. Null when
     * [apk] isn't a zip, has no manifest, or the manifest has no such attribute.
     */
    static Integer versionCode(File apk) {
        byte[] xml;
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(apk)) {
            java.util.zip.ZipEntry entry = zip.getEntry("AndroidManifest.xml");
            if (entry == null) return null;
            try (java.io.InputStream in = zip.getInputStream(entry)) {
                xml = in.readAllBytes();
            }
        } catch (java.io.IOException notAZip) {
            return null;
        }
        java.nio.ByteBuffer b = java.nio.ByteBuffer.wrap(xml).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        if (xml.length < 8 || b.getShort(0) != 0x0003) return null;
        int[] ids = new int[0];
        int at = b.getShort(2) & 0xffff;
        while (at + 8 <= xml.length) {
            int type = b.getShort(at) & 0xffff;
            int header = b.getShort(at + 2) & 0xffff;
            int size = b.getInt(at + 4);
            if (size < 8 || at + size > xml.length) return null;
            if (type == 0x0180) {
                ids = new int[(size - header) / 4];
                for (int i = 0; i < ids.length; i++) ids[i] = b.getInt(at + header + 4 * i);
            } else if (type == 0x0102) {
                int ext = at + header;
                int start = b.getShort(ext + 8) & 0xffff;
                int attributeSize = b.getShort(ext + 10) & 0xffff;
                int count = b.getShort(ext + 12) & 0xffff;
                for (int i = 0; i < count; i++) {
                    int attribute = ext + start + i * attributeSize;
                    if (attribute + 20 > at + size) return null;
                    int name = b.getInt(attribute + 4);
                    if (name >= 0 && name < ids.length && ids[name] == 0x0101021b) {
                        int dataType = b.get(attribute + 15) & 0xff;
                        return dataType == 0x10 || dataType == 0x11 ? b.getInt(attribute + 16) : null;
                    }
                }
                return null;
            }
            at += size;
        }
        return null;
    }

    /** Reads one rule line, split on spaces, into [contracts], or throws naming [lineNumber]. */
    private static void readContract(String[] parts, String lineNumber, List<Contract> contracts) {
        {
            String form = PICKED_FORMS.get(parts[0]);
            if (form != null) {
                Contract picked = readPicked(parts);
                if (picked == null) {
                    throw new IllegalArgumentException("Invalid contract line " + lineNumber + ": expected " + form
                            + " [in [static|instance] <(parameters)return>] [calling [static|instance] <method reference>] [lacking [static|instance] <method or field reference>]"
                            + (form.startsWith("once-call") || form.startsWith("shared-call") ? " [sites <2 or more>|returns]"
                                    : form.startsWith("sole-call") ? " [sites each]" : "")
                            + " [pooled] holding or class-holding <string> [<string> ...]");
                }
                contracts.add(picked);
                return;
            }
            boolean singleCall = parts.length == 4 && parts[0].equals("single-call") && parts[2].equals("in");
            boolean firstCall = parts.length == 4 && parts[0].equals("first-call") && parts[2].equals("on")
                    && parts[3].startsWith("L") && parts[3].endsWith(";");
            boolean firstCallTyped = parts.length == 4 && parts[0].equals("first-call")
                    && parts[2].equals("on-type-named") && parts[3].matches("[A-Za-z][A-Za-z0-9_]*");
            boolean firstCallOutside = parts.length == 4 && parts[0].equals("first-call") && parts[2].equals("outside")
                    && parts[3].startsWith("L") && parts[3].endsWith("/");
            boolean noCall = parts.length == 4 && parts[0].equals("no-call") && parts[2].equals("outside")
                    && parts[3].startsWith("L") && parts[3].endsWith("/");
            if ((!singleCall && !firstCall && !firstCallTyped && !firstCallOutside && !noCall)
                    || !parts[1].contains("->")) {
                throw new IllegalArgumentException("Invalid contract line " + lineNumber
                        + ": expected single-call <method reference> in <caller method name>,"
                        + " first-call <method reference> on <class>,"
                        + " first-call <method reference> on-type-named <GraphQL type>,"
                        + " first-call <method reference> outside <package prefix ending in />,"
                        + " no-call <method reference> outside <package prefix ending in />,"
                        + " or start-call <method reference>, next-call <method reference> after <method reference>,"
                        + " sole-call <method reference> replacing <method reference>,"
                        + " once-call <method reference> or shared-call <method reference>, each then"
                        + " [in [static|instance] <(parameters)return>] [calling [static|instance] <method reference>] [lacking [static|instance] <method or field reference>]"
                        + " [sites <2 or more>|returns, once-call and shared-call only] [sites each, sole-call only]"
                        + " [pooled] holding or class-holding <string> [<string> ...]");
            }
            String kind = firstCallTyped ? TYPED_FIRST_CALL : firstCallOutside ? OUTSIDE_FIRST_CALL : parts[0];
            contracts.add(new Contract(kind, parts[1], parts[3]));
        }
    }

    /** Every instruction of a body with its code-unit address, and where the body ends. */
    private static final class Layout {
        final List<Instruction> instructions = new ArrayList<>();
        final List<Integer> addresses = new ArrayList<>();
        final Map<Integer, Instruction> byAddress = new HashMap<>();
        int size;

        Layout(MethodImplementation impl) {
            int address = 0;
            for (Instruction i : impl.getInstructions()) {
                instructions.add(i);
                addresses.add(address);
                byAddress.put(address, i);
                address += i.getCodeUnits();
            }
            size = address;
        }

        boolean isStart(int address) {
            return byAddress.containsKey(address);
        }
    }

    /** Registers a parameter of this type takes: two for long and double, one for anything else. */
    private static int slots(CharSequence type) {
        char c = type.charAt(0);
        return c == 'J' || c == 'D' ? 2 : 1;
    }

    /** The kind a value of this type has in a register: L object, W wide (low half), I narrow. */
    private static char kindOf(CharSequence type) {
        char c = type.charAt(0);
        if (c == 'J' || c == 'D') return 'W';
        if (c == 'L' || c == '[') return 'L';
        return 'I';
    }

    private static boolean isStaticInvoke(Opcode opcode) {
        return opcode == Opcode.INVOKE_STATIC || opcode == Opcode.INVOKE_STATIC_RANGE;
    }

    /** The invoke kinds whose registers are the callee's receiver and parameters, in order. */
    private static boolean isPlainInvoke(Opcode opcode) {
        switch (opcode) {
            case INVOKE_VIRTUAL: case INVOKE_SUPER: case INVOKE_DIRECT: case INVOKE_STATIC:
            case INVOKE_INTERFACE: case INVOKE_VIRTUAL_RANGE: case INVOKE_SUPER_RANGE:
            case INVOKE_DIRECT_RANGE: case INVOKE_STATIC_RANGE: case INVOKE_INTERFACE_RANGE:
                return true;
            default:
                return false;
        }
    }

    /** The registers an invoke passes, in argument order. */
    private static int[] invokeRegisters(Instruction i) {
        if (i instanceof RegisterRangeInstruction) {
            RegisterRangeInstruction r = (RegisterRangeInstruction) i;
            int[] regs = new int[r.getRegisterCount()];
            for (int k = 0; k < regs.length; k++) regs[k] = r.getStartRegister() + k;
            return regs;
        }
        FiveRegisterInstruction r = (FiveRegisterInstruction) i;
        int[] all = { r.getRegisterC(), r.getRegisterD(), r.getRegisterE(), r.getRegisterF(), r.getRegisterG() };
        int[] regs = new int[r.getRegisterCount()];
        System.arraycopy(all, 0, regs, 0, regs.length);
        return regs;
    }

    /**
     * For each instruction, the parameter registers some path from the entry may have written
     * before it runs, as bits counted from the first parameter register, or null where no path
     * reaches it. A register no path has written still holds its argument, so its kind is known.
     * An exception edge carries the state after the throwing instruction, which only adds writes,
     * so wherever a path is in doubt the check that reads this stays quiet.
     */
    private static BitSet[] parameterWrites(MethodImplementation impl, Layout layout, int firstParameter) {
        int count = layout.instructions.size();
        BitSet[] before = new BitSet[count];
        if (count == 0) return before;
        Map<Integer, Integer> indexAt = new HashMap<>();
        for (int k = 0; k < count; k++) indexAt.put(layout.addresses.get(k), k);
        Deque<Integer> work = new ArrayDeque<>();
        before[0] = new BitSet();
        work.add(0);
        while (!work.isEmpty()) {
            int k = work.poll();
            Instruction i = layout.instructions.get(k);
            Opcode opcode = i.getOpcode();
            int at = layout.addresses.get(k);
            BitSet after = (BitSet) before[k].clone();
            if (opcode.setsRegister() && i instanceof OneRegisterInstruction) {
                int destination = ((OneRegisterInstruction) i).getRegisterA();
                int last = destination + (opcode.setsWideRegister() ? 1 : 0);
                for (int r = Math.max(destination, firstParameter); r <= last; r++) after.set(r - firstParameter);
            }
            List<Integer> next = new ArrayList<>();
            if (opcode.canContinue()) next.add(at + i.getCodeUnits());
            if (i instanceof OffsetInstruction && opcode != Opcode.FILL_ARRAY_DATA) {
                int target = at + ((OffsetInstruction) i).getCodeOffset();
                if (opcode == Opcode.PACKED_SWITCH || opcode == Opcode.SPARSE_SWITCH) {
                    Instruction payload = layout.byAddress.get(target);
                    if (payload instanceof SwitchPayload) {
                        for (SwitchElement element : ((SwitchPayload) payload).getSwitchElements()) {
                            next.add(at + element.getOffset());
                        }
                    }
                } else {
                    next.add(target);
                }
            }
            if (opcode.canThrow()) {
                for (TryBlock<? extends ExceptionHandler> block : impl.getTryBlocks()) {
                    int start = block.getStartCodeAddress();
                    if (at < start || at >= start + block.getCodeUnitCount()) continue;
                    for (ExceptionHandler handler : block.getExceptionHandlers()) {
                        next.add(handler.getHandlerCodeAddress());
                    }
                }
            }
            for (int address : next) {
                Integer successor = indexAt.get(address);
                if (successor == null) continue;
                if (before[successor] == null) {
                    before[successor] = (BitSet) after.clone();
                    work.add(successor);
                    continue;
                }
                BitSet merged = (BitSet) before[successor].clone();
                merged.or(after);
                if (!merged.equals(before[successor])) {
                    before[successor] = merged;
                    work.add(successor);
                }
            }
        }
        return before;
    }

    private static boolean isMoveResult(Opcode opcode) {
        return opcode == Opcode.MOVE_RESULT || opcode == Opcode.MOVE_RESULT_WIDE
                || opcode == Opcode.MOVE_RESULT_OBJECT;
    }

    /**
     * The kind each register holds before each instruction, along every path from the entry, or
     * null where no path reaches it: L an object, I a narrow value, Z a zero constant (narrow or
     * null), W and w the halves of a wide value, B and b the halves of one whose other half was
     * overwritten, C a register the paths that meet there disagree about, T unknown. The
     * parameters start with their declared kinds; constants, moves, move-results and the plain
     * object producers set theirs; a wide result sets a pair; anything else leaves T, which no
     * check reads. Where paths meet, the kinds join the way ART merges them (see join), so a pair
     * broken or a width changed on one arm of a branch is still a finding after the arms rejoin.
     * An exception edge carries the kinds from before the throwing instruction, as ART's does: the
     * exception leaves before the instruction writes anything.
     */
    private static char[][] registerKinds(MethodImplementation impl, Layout layout,
            Map<Integer, Character> parameterKind) {
        int count = layout.instructions.size();
        int registers = impl.getRegisterCount();
        char[][] before = new char[count][];
        if (count == 0) return before;
        Map<Integer, Integer> indexAt = new HashMap<>();
        for (int k = 0; k < count; k++) indexAt.put(layout.addresses.get(k), k);
        char[] entry = new char[registers];
        java.util.Arrays.fill(entry, 'T');
        for (Map.Entry<Integer, Character> p : parameterKind.entrySet()) {
            if (p.getKey() < registers) entry[p.getKey()] = p.getValue();
        }
        Deque<Integer> work = new ArrayDeque<>();
        before[0] = entry;
        work.add(0);
        while (!work.isEmpty()) {
            int k = work.poll();
            Instruction i = layout.instructions.get(k);
            Opcode opcode = i.getOpcode();
            int at = layout.addresses.get(k);
            char[] after = transfer(i, before[k]);
            List<Integer> next = new ArrayList<>();
            if (opcode.canContinue()) next.add(at + i.getCodeUnits());
            if (i instanceof OffsetInstruction && opcode != Opcode.FILL_ARRAY_DATA) {
                int target = at + ((OffsetInstruction) i).getCodeOffset();
                if (opcode == Opcode.PACKED_SWITCH || opcode == Opcode.SPARSE_SWITCH) {
                    Instruction payload = layout.byAddress.get(target);
                    if (payload instanceof SwitchPayload) {
                        for (SwitchElement element : ((SwitchPayload) payload).getSwitchElements()) {
                            next.add(at + element.getOffset());
                        }
                    }
                } else {
                    next.add(target);
                }
            }
            List<Integer> handlers = new ArrayList<>();
            if (opcode.canThrow()) {
                for (TryBlock<? extends ExceptionHandler> block : impl.getTryBlocks()) {
                    int start = block.getStartCodeAddress();
                    if (at < start || at >= start + block.getCodeUnitCount()) continue;
                    for (ExceptionHandler handler : block.getExceptionHandlers()) {
                        handlers.add(handler.getHandlerCodeAddress());
                    }
                }
            }
            for (int address : next) flow(before, indexAt, work, address, after);
            for (int address : handlers) flow(before, indexAt, work, address, before[k]);
        }
        return before;
    }

    private static void flow(char[][] before, Map<Integer, Integer> indexAt, Deque<Integer> work,
            int address, char[] state) {
        Integer successor = indexAt.get(address);
        if (successor == null) return;
        if (before[successor] == null) {
            before[successor] = state.clone();
            work.add(successor);
            return;
        }
        boolean changed = false;
        char[] into = before[successor];
        for (int r = 0; r < into.length; r++) {
            char joined = join(into[r], state[r]);
            if (joined != into[r]) {
                into[r] = joined;
                changed = true;
            }
        }
        if (changed) work.add(successor);
    }

    /**
     * One register's kind where two paths meet, as ART merges it. A zero is a null or a zero, so it
     * takes the other side's object or narrow kind, and a pair broken on one path is broken. Any
     * other two known kinds make C, a conflict: ART lets a move copy one, and fails every other
     * read of it. T stays T, since a register this doesn't know is never judged.
     */
    private static char join(char a, char b) {
        if (a == b) return a;
        if (a == 'T' || b == 'T') return 'T';
        if (a == 'Z' && (b == 'L' || b == 'I')) return b;
        if (b == 'Z' && (a == 'L' || a == 'I')) return a;
        if ((a == 'W' && b == 'B') || (a == 'B' && b == 'W')) return 'B';
        if ((a == 'w' && b == 'b') || (a == 'b' && b == 'w')) return 'b';
        return 'C';
    }

    /** A narrow or object move: ART lets one copy a conflict, which fails only where it's used. */
    private static boolean copiesConflict(Opcode opcode) {
        switch (opcode) {
            case MOVE: case MOVE_FROM16: case MOVE_16:
            case MOVE_OBJECT: case MOVE_OBJECT_FROM16: case MOVE_OBJECT_16:
                return true;
            default:
                return false;
        }
    }

    /** The kinds after one instruction. */
    private static char[] transfer(Instruction i, char[] in) {
        Opcode opcode = i.getOpcode();
        if (!opcode.setsRegister() || !(i instanceof OneRegisterInstruction)) return in;
        char[] out = in.clone();
        int a = ((OneRegisterInstruction) i).getRegisterA();
        // A move copies its source's kind, a conflict included, unless the read is already a
        // finding: then what it wrote is unknown, and the one mistake is reported once rather
        // than at every later use.
        if (opcode.setsWideRegister()) {
            char low = 'W', high = 'w';
            if (opcode == Opcode.MOVE_WIDE || opcode == Opcode.MOVE_WIDE_FROM16 || opcode == Opcode.MOVE_WIDE_16) {
                int b = ((TwoRegisterInstruction) i).getRegisterB();
                boolean wide = b + 1 < in.length && in[b] == 'W' && in[b + 1] == 'w';
                low = wide ? 'W' : 'T';
                high = wide ? 'w' : 'T';
            }
            write(out, a, low);
            write(out, a + 1, high);
            return out;
        }
        char kind;
        switch (opcode) {
            case CONST_4: case CONST_16: case CONST: case CONST_HIGH16:
                kind = ((com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction) i)
                        .getNarrowLiteral() == 0 ? 'Z' : 'I';
                break;
            case MOVE: case MOVE_FROM16: case MOVE_16: {
                int b = ((TwoRegisterInstruction) i).getRegisterB();
                char source = b < in.length ? in[b] : 'T';
                kind = source == 'C' || (source != 'T' && readableAs(source, 'I')) ? source : 'T';
                break;
            }
            case MOVE_OBJECT: case MOVE_OBJECT_FROM16: case MOVE_OBJECT_16: {
                int b = ((TwoRegisterInstruction) i).getRegisterB();
                char source = b < in.length ? in[b] : 'T';
                kind = source == 'C' || (source != 'T' && readableAs(source, 'L')) ? source : 'T';
                break;
            }
            case MOVE_RESULT: case INSTANCE_OF: case ARRAY_LENGTH:
            case IGET: case IGET_BOOLEAN: case IGET_BYTE: case IGET_CHAR: case IGET_SHORT:
            case SGET: case SGET_BOOLEAN: case SGET_BYTE: case SGET_CHAR: case SGET_SHORT:
            case AGET: case AGET_BOOLEAN: case AGET_BYTE: case AGET_CHAR: case AGET_SHORT:
                kind = 'I';
                break;
            case MOVE_RESULT_OBJECT: case MOVE_EXCEPTION: case CONST_STRING: case CONST_STRING_JUMBO:
            case CONST_CLASS: case NEW_INSTANCE: case NEW_ARRAY: case CHECK_CAST:
            case IGET_OBJECT: case SGET_OBJECT: case AGET_OBJECT:
                kind = 'L';
                break;
            default:
                // Arithmetic, compares and conversions that don't set a pair set a narrow value.
                kind = arithmeticOperands(opcode) != null ? 'I' : 'T';
        }
        write(out, a, kind);
        return out;
    }

    /**
     * One register's new kind, and the wide pair it breaks if it was half of one. ART keeps the
     * half that wasn't written as it was and checks the pair where it's read, so the half left
     * behind can't be read as anything: writing over the upper half leaves the lower half as B,
     * and writing over the lower half leaves the upper half as b. A patch that borrows either half
     * of a live long as a free local does this, and so does a wide write that lands one register
     * below a live pair.
     */
    private static void write(char[] out, int register, char kind) {
        // Out of range has no kind to hold; the register check in structuralFindings reports it.
        if (register >= out.length) return;
        if (out[register] == 'W' && register + 1 < out.length && out[register + 1] == 'w' && kind != 'W') {
            out[register + 1] = 'b';
        }
        if (out[register] == 'w' && register > 0 && out[register - 1] == 'W' && kind != 'w') {
            out[register - 1] = 'B';
        }
        out[register] = kind;
    }

    /**
     * Whether a register of this kind can be read as that kind. T is never in doubt here; B, b, w
     * and C can't be read as anything, and W only as the pair it starts. E is what a test against
     * zero or an equality test takes: a narrow value or an object.
     */
    private static boolean readableAs(char have, char want) {
        if (have == 'T') return true;
        if (have == 'B') return false;
        switch (want) {
            case 'W': return have == 'W';
            case 'I': return have == 'I' || have == 'Z';
            case 'L': return have == 'L' || have == 'Z';
            case 'E': return have == 'I' || have == 'Z' || have == 'L';
            default: return true;
        }
    }

    private static final java.util.regex.Pattern WIDE_PAIR = java.util.regex.Pattern.compile(
            "(add|sub|mul|div|rem|and|or|xor)-(long|double)(/2addr)?|cmp-long|cmp[lg]-double");
    private static final java.util.regex.Pattern WIDE_SHIFT = java.util.regex.Pattern.compile(
            "(shl|shr|ushr)-long(/2addr)?");
    private static final java.util.regex.Pattern NARROW_PAIR = java.util.regex.Pattern.compile(
            "(add|sub|mul|div|rem|and|or|xor|shl|shr|ushr)-(int|float)(/2addr)?|cmp[lg]-float");
    private static final java.util.regex.Pattern NARROW_LITERAL = java.util.regex.Pattern.compile(
            "(add|rsub|mul|div|rem|and|or|xor|shl|shr|ushr)-int/lit(8|16)|rsub-int");
    private static final java.util.regex.Pattern WIDE_SINGLE = java.util.regex.Pattern.compile(
            "(neg|not)-(long|double)|(long|double)-to-(int|long|float|double)");
    private static final java.util.regex.Pattern NARROW_SINGLE = java.util.regex.Pattern.compile(
            "(neg|not)-(int|float)|(int|float)-to-(int|long|float|double|byte|char|short)");

    /** The kinds an arithmetic, compare or conversion instruction reads its operands as, or null. */
    private static char[] arithmeticOperands(Opcode opcode) {
        String name = opcode.name;
        if (WIDE_PAIR.matcher(name).matches()) return new char[]{'W', 'W'};
        if (WIDE_SHIFT.matcher(name).matches()) return new char[]{'W', 'I'};
        if (NARROW_PAIR.matcher(name).matches()) return new char[]{'I', 'I'};
        if (NARROW_LITERAL.matcher(name).matches() || NARROW_SINGLE.matcher(name).matches()) return new char[]{'I'};
        if (WIDE_SINGLE.matcher(name).matches()) return new char[]{'W'};
        return null;
    }

    private static void read(List<int[]> reads, int register, char kind) {
        reads.add(new int[]{register, kind});
    }

    /** Every register an instruction reads as a value, with the kind it reads it as. */
    private static List<int[]> valueReads(Instruction i) {
        List<int[]> reads = new ArrayList<>();
        Opcode opcode = i.getOpcode();
        switch (opcode) {
            case MOVE: case MOVE_FROM16: case MOVE_16:
                read(reads, ((TwoRegisterInstruction) i).getRegisterB(), 'I');
                return reads;
            case MOVE_WIDE: case MOVE_WIDE_FROM16: case MOVE_WIDE_16:
                read(reads, ((TwoRegisterInstruction) i).getRegisterB(), 'W');
                return reads;
            case MOVE_OBJECT: case MOVE_OBJECT_FROM16: case MOVE_OBJECT_16:
                read(reads, ((TwoRegisterInstruction) i).getRegisterB(), 'L');
                return reads;
            case RETURN:
            case SPUT: case SPUT_BOOLEAN: case SPUT_BYTE: case SPUT_CHAR: case SPUT_SHORT:
                read(reads, ((OneRegisterInstruction) i).getRegisterA(), 'I');
                return reads;
            case RETURN_WIDE: case SPUT_WIDE:
                read(reads, ((OneRegisterInstruction) i).getRegisterA(), 'W');
                return reads;
            case RETURN_OBJECT: case SPUT_OBJECT:
                read(reads, ((OneRegisterInstruction) i).getRegisterA(), 'L');
                return reads;
            case IPUT: case IPUT_BOOLEAN: case IPUT_BYTE: case IPUT_CHAR: case IPUT_SHORT:
                read(reads, ((TwoRegisterInstruction) i).getRegisterA(), 'I');
                read(reads, ((TwoRegisterInstruction) i).getRegisterB(), 'L');
                return reads;
            case IPUT_WIDE:
                read(reads, ((TwoRegisterInstruction) i).getRegisterA(), 'W');
                read(reads, ((TwoRegisterInstruction) i).getRegisterB(), 'L');
                return reads;
            case IPUT_OBJECT:
                read(reads, ((TwoRegisterInstruction) i).getRegisterA(), 'L');
                read(reads, ((TwoRegisterInstruction) i).getRegisterB(), 'L');
                return reads;
            case IGET: case IGET_BOOLEAN: case IGET_BYTE: case IGET_CHAR: case IGET_SHORT:
            case IGET_WIDE: case IGET_OBJECT:
                read(reads, ((TwoRegisterInstruction) i).getRegisterB(), 'L');
                return reads;
            case APUT: case APUT_BOOLEAN: case APUT_BYTE: case APUT_CHAR: case APUT_SHORT:
            case APUT_WIDE: case APUT_OBJECT: {
                ThreeRegisterInstruction t = (ThreeRegisterInstruction) i;
                char value = opcode == Opcode.APUT_WIDE ? 'W' : opcode == Opcode.APUT_OBJECT ? 'L' : 'I';
                read(reads, t.getRegisterA(), value);
                read(reads, t.getRegisterB(), 'L');
                read(reads, t.getRegisterC(), 'I');
                return reads;
            }
            case AGET: case AGET_BOOLEAN: case AGET_BYTE: case AGET_CHAR: case AGET_SHORT:
            case AGET_WIDE: case AGET_OBJECT: {
                ThreeRegisterInstruction t = (ThreeRegisterInstruction) i;
                read(reads, t.getRegisterB(), 'L');
                read(reads, t.getRegisterC(), 'I');
                return reads;
            }
            // Each register as ART's verifier checks it. A test against zero or for equality takes
            // a narrow value or an object, an ordering, a switch or a new array's size takes a
            // narrow value, and a lock, a throw, a cast, a type test, or an array to measure or
            // fill takes an object. An equality test's two registers also have to agree, which
            // structuralFindings checks as a pair.
            case IF_EQZ: case IF_NEZ:
                read(reads, ((OneRegisterInstruction) i).getRegisterA(), 'E');
                return reads;
            case IF_EQ: case IF_NE:
                read(reads, ((TwoRegisterInstruction) i).getRegisterA(), 'E');
                read(reads, ((TwoRegisterInstruction) i).getRegisterB(), 'E');
                return reads;
            case IF_LTZ: case IF_GEZ: case IF_GTZ: case IF_LEZ:
            case PACKED_SWITCH: case SPARSE_SWITCH:
                read(reads, ((OneRegisterInstruction) i).getRegisterA(), 'I');
                return reads;
            case IF_LT: case IF_GE: case IF_GT: case IF_LE:
                read(reads, ((TwoRegisterInstruction) i).getRegisterA(), 'I');
                read(reads, ((TwoRegisterInstruction) i).getRegisterB(), 'I');
                return reads;
            case MONITOR_ENTER: case MONITOR_EXIT: case THROW: case CHECK_CAST: case FILL_ARRAY_DATA:
                read(reads, ((OneRegisterInstruction) i).getRegisterA(), 'L');
                return reads;
            case INSTANCE_OF: case ARRAY_LENGTH:
                read(reads, ((TwoRegisterInstruction) i).getRegisterB(), 'L');
                return reads;
            case NEW_ARRAY:
                read(reads, ((TwoRegisterInstruction) i).getRegisterB(), 'I');
                return reads;
            case FILLED_NEW_ARRAY: case FILLED_NEW_ARRAY_RANGE: {
                // Each element as the array holds it: an object, or a narrow value.
                Reference type = ((ReferenceInstruction) i).getReference();
                if (!(type instanceof TypeReference)) return reads;
                char element = kindOf(((TypeReference) type).getType().substring(1));
                for (int register : invokeRegisters(i)) read(reads, register, element);
                return reads;
            }
            default:
                break;
        }
        char[] operands = arithmeticOperands(opcode);
        if (operands == null) return reads;
        int[] registers;
        if (i instanceof ThreeRegisterInstruction) {
            registers = new int[]{((ThreeRegisterInstruction) i).getRegisterB(), ((ThreeRegisterInstruction) i).getRegisterC()};
        } else if (i instanceof TwoRegisterInstruction && opcode.name.endsWith("/2addr")) {
            registers = new int[]{((TwoRegisterInstruction) i).getRegisterA(), ((TwoRegisterInstruction) i).getRegisterB()};
        } else if (i instanceof TwoRegisterInstruction) {
            registers = new int[]{((TwoRegisterInstruction) i).getRegisterB()};
        } else {
            return reads;
        }
        for (int k = 0; k < Math.min(operands.length, registers.length); k++) read(reads, registers[k], operands[k]);
        return reads;
    }

    /**
     * The structural findings for one method, each as "category: detail". The parameter check
     * reads a register only where no path from the entry has written it, where the value can
     * only be the argument the method was called with.
     */
    private static List<String> structuralFindings(ClassDef cd, Method m) {
        List<String> findings = new ArrayList<>();
        MethodImplementation impl = m.getImplementation();
        if (impl == null) return findings;
        Layout layout = new Layout(impl);

        // Registers: every one an instruction names, and the upper half of each wide value it
        // writes or reads, has to be below the count the method declares. ART checks that for each
        // instruction before it follows any path, so one out of range fails the class wherever it
        // sits, reachable or not. The kind checks further down have no kind to give such a
        // register and step over it, which is why it's a finding here, once for each instruction.
        int registerCount = impl.getRegisterCount();
        for (int k = 0; k < layout.instructions.size(); k++) {
            Instruction i = layout.instructions.get(k);
            int reach = reach(i);
            if (reach >= registerCount) {
                findings.add("register: " + i.getOpcode().name + " at " + layout.addresses.get(k) + " reaches v" + reach
                        + ", and the method declares " + registerCount + (registerCount == 1 ? " register" : " registers"));
            }
        }

        // A move-result takes the result of the instruction right before it, so an instruction
        // injected between an invoke and its move-result leaves nothing to take.
        for (int k = 0; k < layout.instructions.size(); k++) {
            if (!isMoveResult(layout.instructions.get(k).getOpcode())) continue;
            if (k == 0 || !layout.instructions.get(k - 1).getOpcode().setsResult()) {
                findings.add("result: " + layout.instructions.get(k).getOpcode().name + " at "
                        + layout.addresses.get(k) + " does not follow an invoke");
            }
        }

        // Branches and switch cases.
        for (int k = 0; k < layout.instructions.size(); k++) {
            Instruction i = layout.instructions.get(k);
            if (!(i instanceof OffsetInstruction)) continue;
            int at = layout.addresses.get(k);
            int target = at + ((OffsetInstruction) i).getCodeOffset();
            Opcode opcode = i.getOpcode();
            if (target == at && opcode != Opcode.GOTO_32) {
                findings.add("branch: " + opcode.name + " at " + at + " branches to itself");
                continue;
            }
            if (!layout.isStart(target)) {
                findings.add("branch: " + opcode.name + " at " + at + " targets " + target
                        + ", which is not the start of an instruction");
                continue;
            }
            Instruction payload = layout.byAddress.get(target);
            if (opcode == Opcode.PACKED_SWITCH || opcode == Opcode.SPARSE_SWITCH) {
                if (!(payload instanceof SwitchPayload)) {
                    findings.add("branch: " + opcode.name + " at " + at + " points at " + target
                            + ", which is not a switch payload");
                    continue;
                }
                // Each switch reads its own kind of table, and ART checks the table's signature
                // against the switch ("wrong signature for switch table").
                Opcode wanted = opcode == Opcode.PACKED_SWITCH ? Opcode.PACKED_SWITCH_PAYLOAD : Opcode.SPARSE_SWITCH_PAYLOAD;
                if (payload.getOpcode() != wanted) {
                    findings.add("branch: " + opcode.name + " at " + at + " points at " + target + ", a "
                            + payload.getOpcode().name + " rather than the " + wanted.name + " it reads");
                    continue;
                }
                for (SwitchElement element : ((SwitchPayload) payload).getSwitchElements()) {
                    int caseTarget = at + element.getOffset();
                    if (!layout.isStart(caseTarget)) {
                        findings.add("branch: " + opcode.name + " at " + at + " sends case "
                                + element.getKey() + " to " + caseTarget
                                + ", which is not the start of an instruction");
                        continue;
                    }
                    String bad = badLanding(layout.byAddress.get(caseTarget));
                    if (bad != null) {
                        findings.add("branch: " + opcode.name + " at " + at + " sends case " + element.getKey()
                                + " to " + caseTarget + ", " + bad + ", which a branch may not land on");
                    }
                }
            } else if (opcode == Opcode.FILL_ARRAY_DATA) {
                if (!(payload instanceof ArrayPayload)) {
                    findings.add("branch: fill-array-data at " + at + " points at " + target
                            + ", which is not an array payload");
                }
            } else {
                String bad = badLanding(payload);
                if (bad != null) {
                    findings.add("branch: " + opcode.name + " at " + at + " targets " + target + ", " + bad
                            + ", which a branch may not land on");
                }
            }
        }

        // Try ranges and handlers.
        for (TryBlock<? extends ExceptionHandler> block : impl.getTryBlocks()) {
            int start = block.getStartCodeAddress();
            int end = start + block.getCodeUnitCount();
            if (block.getCodeUnitCount() <= 0) {
                findings.add("try: a try range at " + start + " covers nothing");
            }
            if (!layout.isStart(start)) {
                findings.add("try: a try range starts at " + start + ", which is not the start of an instruction");
            }
            if (end > layout.size || (end != layout.size && !layout.isStart(end))) {
                findings.add("try: a try range ends at " + end + ", which is not an instruction boundary");
            }
            for (ExceptionHandler handler : block.getExceptionHandlers()) {
                int address = handler.getHandlerCodeAddress();
                if (!layout.isStart(address)) {
                    findings.add("try: a handler for " + handler.getExceptionType() + " is at "
                            + address + ", which is not the start of an instruction");
                } else if (isMoveResult(layout.byAddress.get(address).getOpcode())) {
                    findings.add("try: a handler for " + handler.getExceptionType() + " starts with a move-result at "
                            + address);
                } else if (isPayload(layout.byAddress.get(address))) {
                    findings.add("try: a handler for " + handler.getExceptionType() + " starts at a payload at "
                            + address);
                }
            }
        }

        // Invokes: as many registers as the callee takes, and each wide argument in a pair.
        for (int k = 0; k < layout.instructions.size(); k++) {
            Instruction i = layout.instructions.get(k);
            Opcode opcode = i.getOpcode();
            if (!isPlainInvoke(opcode) || !(i instanceof ReferenceInstruction)
                    || !(((ReferenceInstruction) i).getReference() instanceof MethodReference)) continue;
            MethodReference callee = (MethodReference) ((ReferenceInstruction) i).getReference();
            List<Character> expected = expectedArguments(opcode, callee);
            int[] regs = invokeRegisters(i);
            int at = layout.addresses.get(k);
            if (regs.length != expected.size()) {
                findings.add("invoke: " + opcode.name + " at " + at + " passes " + regs.length
                        + (regs.length == 1 ? " register" : " registers") + " to " + callee
                        + ", which takes " + expected.size());
                continue;
            }
            for (int a = 0; a < regs.length; a++) {
                if (expected.get(a) == 'w' && regs[a] != regs[a - 1] + 1) {
                    findings.add("invoke: " + opcode.name + " at " + at + " splits a wide argument of "
                            + callee + " across v" + regs[a - 1] + " and v" + regs[a]);
                }
            }
        }

        // Parameters: registerCount minus the ins, then this, then each parameter in order.
        boolean isStatic = AccessFlags.STATIC.isSet(m.getAccessFlags());
        int ins = isStatic ? 0 : 1;
        for (CharSequence p : m.getParameterTypes()) ins += slots(p);
        int firstParameter = impl.getRegisterCount() - ins;
        if (firstParameter < 0) {
            findings.add("parameter: declares " + impl.getRegisterCount() + " registers but its parameters need " + ins);
            return findings;
        }
        Map<Integer, Character> parameterKind = new HashMap<>();
        int register = firstParameter;
        if (!isStatic) parameterKind.put(register++, 'L');
        for (CharSequence p : m.getParameterTypes()) {
            char kind = kindOf(p);
            parameterKind.put(register, kind);
            if (kind == 'W') parameterKind.put(register + 1, 'w');
            register += slots(p);
        }

        // Kinds: a read of a register that every path gives the wrong kind. Where no path has
        // written the register it still holds its argument, and the finding is the parameter
        // layout's (the static and wide off-by-one); otherwise the body wrote the wrong width,
        // such as a narrow const left where a const-wide was.
        BitSet[] writes = parameterWrites(impl, layout, firstParameter);
        char[][] kinds = registerKinds(impl, layout, parameterKind);
        for (int k = 0; k < layout.instructions.size(); k++) {
            if (kinds[k] == null || writes[k] == null) continue;
            Instruction i = layout.instructions.get(k);
            Opcode opcode = i.getOpcode();
            int at = layout.addresses.get(k);

            for (int[] read : valueReads(i)) {
                // A register out of range is already a register finding for this instruction.
                if (read[0] >= kinds[k].length) continue;
                char have = kinds[k][read[0]];
                if (readableAs(have, (char) read[1]) || (have == 'C' && copiesConflict(opcode))) continue;
                findings.add(origin(read[0], firstParameter, writes[k], have) + opcode.name + " at " + at
                        + " reads v" + read[0] + ", which holds " + describe(have)
                        + ", as " + describe((char) read[1]));
            }

            // An equality test compares two objects or two narrow values, and a zero may stand
            // for either. Each register passes the read above on its own, so an int tested
            // against an object is only caught as a pair; ART refuses it ("args to if-eq/if-ne
            // must both be references or integral").
            if (opcode == Opcode.IF_EQ || opcode == Opcode.IF_NE) {
                int first = ((TwoRegisterInstruction) i).getRegisterA();
                int second = ((TwoRegisterInstruction) i).getRegisterB();
                if (first < kinds[k].length && second < kinds[k].length) {
                    char a = kinds[k][first];
                    char b = kinds[k][second];
                    if ((a == 'I' && b == 'L') || (a == 'L' && b == 'I')) {
                        findings.add("width: " + opcode.name + " at " + at + " compares v" + first + ", which holds "
                                + describe(a) + ", with v" + second + ", which holds " + describe(b));
                    }
                }
            }

            if (!isPlainInvoke(opcode) || !(i instanceof ReferenceInstruction)
                    || !(((ReferenceInstruction) i).getReference() instanceof MethodReference)) continue;
            MethodReference callee = (MethodReference) ((ReferenceInstruction) i).getReference();
            List<Character> expected = expectedArguments(opcode, callee);
            int[] regs = invokeRegisters(i);
            if (regs.length != expected.size()) continue;
            for (int a = 0; a < regs.length; a++) {
                char want = expected.get(a);
                // The upper half of a wide argument is checked with its pair, and a register out
                // of range is already a register finding for this instruction.
                if (want == 'w' || regs[a] >= kinds[k].length) continue;
                char have = kinds[k][regs[a]];
                if (!readableAs(have, want)) {
                    findings.add(origin(regs[a], firstParameter, writes[k], have) + opcode.name + " at " + at
                            + " passes v" + regs[a] + ", which holds " + describe(have) + ", where "
                            + callee + " takes " + describe(want));
                }
            }
        }

        // A move-exception takes the exception a handler caught, so only a throw may reach it.
        // Falling into one from the instruction above is what ART calls flowing through to it,
        // and the method's entry reaches one at the very start the same way.
        if (!layout.instructions.isEmpty() && layout.instructions.get(0).getOpcode() == Opcode.MOVE_EXCEPTION) {
            findings.add("try: move-exception at 0 is reached from the method's entry");
        }
        for (int k = 1; k < layout.instructions.size(); k++) {
            if (layout.instructions.get(k).getOpcode() != Opcode.MOVE_EXCEPTION) continue;
            Instruction above = layout.instructions.get(k - 1);
            if (kinds[k - 1] != null && above.getOpcode().canContinue()) {
                findings.add("try: move-exception at " + layout.addresses.get(k) + " is reached by falling through from "
                        + above.getOpcode().name + " at " + layout.addresses.get(k - 1));
            }
        }

        // A payload is data, and ART fails the class wherever flow reaches one. A branch, a case
        // or a handler sent to one is reported above; falling into one from the instruction above
        // it, which a return or goto removed from before a switch table leaves, and a payload at
        // the very start are the other ways in.
        if (!layout.instructions.isEmpty() && isPayload(layout.instructions.get(0))) {
            findings.add("branch: the payload at 0 is reached from the method's entry");
        }
        for (int k = 1; k < layout.instructions.size(); k++) {
            if (!isPayload(layout.instructions.get(k))) continue;
            Instruction above = layout.instructions.get(k - 1);
            if (kinds[k - 1] != null && above.getOpcode().canContinue()) {
                findings.add("branch: the payload at " + layout.addresses.get(k) + " is reached by falling through from "
                        + above.getOpcode().name + " at " + layout.addresses.get(k - 1));
            }
        }

        // Flow may not run off the end of the code either. A method whose last return was removed
        // or nopped leaves its last instruction able to continue into nothing, and ART refuses the
        // class ("Execution can walk off end of code area").
        if (!layout.instructions.isEmpty()) {
            int last = layout.instructions.size() - 1;
            Instruction end = layout.instructions.get(last);
            if (kinds[last] != null && !isPayload(end) && end.getOpcode().canContinue()) {
                findings.add("branch: " + end.getOpcode().name + " at " + layout.addresses.get(last)
                        + " runs off the end of the code");
            }
        }
        return findings;
    }

    /**
     * The highest register an instruction touches: every register it names, the upper half of a
     * wide value it writes, and the upper half of each wide value it reads (valueReads knows which
     * operands those are, opcode by opcode). -1 for an instruction with no register.
     */
    private static int reach(Instruction i) {
        int high = -1;
        if (i instanceof RegisterRangeInstruction) {
            RegisterRangeInstruction r = (RegisterRangeInstruction) i;
            high = r.getStartRegister() + r.getRegisterCount() - 1;
        } else if (i instanceof FiveRegisterInstruction) {
            for (int register : invokeRegisters(i)) high = Math.max(high, register);
        } else if (i instanceof ThreeRegisterInstruction) {
            ThreeRegisterInstruction r = (ThreeRegisterInstruction) i;
            high = Math.max(r.getRegisterA(), Math.max(r.getRegisterB(), r.getRegisterC()));
        } else if (i instanceof TwoRegisterInstruction) {
            TwoRegisterInstruction r = (TwoRegisterInstruction) i;
            high = Math.max(r.getRegisterA(), r.getRegisterB());
        } else if (i instanceof OneRegisterInstruction) {
            high = ((OneRegisterInstruction) i).getRegisterA();
        }
        if (i.getOpcode().setsWideRegister() && i instanceof OneRegisterInstruction) {
            high = Math.max(high, ((OneRegisterInstruction) i).getRegisterA() + 1);
        }
        for (int[] read : valueReads(i)) {
            if (read[1] == 'W') high = Math.max(high, read[0] + 1);
        }
        return high;
    }

    /**
     * "parameter" for a register that still holds its argument on every path, else "width". A
     * broken pair or a conflict is always the body's doing, even on an argument's register.
     */
    private static String origin(int register, int firstParameter, BitSet written, char have) {
        if (have == 'B' || have == 'b' || have == 'C') return "width: ";
        boolean argument = register >= firstParameter && !written.get(register - firstParameter);
        return argument ? "parameter: " : "width: ";
    }

    /** A switch or array payload: data inside the code, which ART fails the moment flow reaches it. */
    private static boolean isPayload(Instruction i) {
        return i instanceof SwitchPayload || i instanceof ArrayPayload;
    }

    /**
     * What a branch or switch case may not land on, or null: ART refuses a move-result or
     * move-exception there, and a payload is data ("encountered data table in instruction stream").
     */
    private static String badLanding(Instruction landing) {
        if (landing == null) return null;
        if (isPayload(landing)) return "a payload";
        Opcode opcode = landing.getOpcode();
        if (isMoveResult(opcode)) return "a move-result";
        if (opcode == Opcode.MOVE_EXCEPTION) return "a move-exception";
        return null;
    }

    /** The kind of each register an invoke passes: the receiver, then each parameter's slots. */
    private static List<Character> expectedArguments(Opcode opcode, MethodReference callee) {
        List<Character> expected = new ArrayList<>();
        if (!isStaticInvoke(opcode)) expected.add('L');
        for (CharSequence p : callee.getParameterTypes()) {
            expected.add(kindOf(p));
            if (slots(p) == 2) expected.add('w');
        }
        return expected;
    }

    private static String describe(char kind) {
        switch (kind) {
            case 'L': return "an object";
            case 'W': return "a wide value";
            case 'w': return "the upper half of a wide value";
            case 'B': return "the lower half of a wide value whose upper half was overwritten";
            case 'b': return "the upper half of a wide value whose lower half was overwritten";
            case 'C': return "a different kind depending on the path taken";
            case 'Z': return "a zero constant";
            case 'E': return "a narrow value or an object";
            default: return "a narrow value";
        }
    }

    /**
     * Holds every changed and added method of the patched APK to the structural rules, and counts
     * each contract's call sites across the whole APK. Returns method signature to findings, with
     * contract results under the pseudo-method "contract". [clean] is the build the patched one
     * came from, which a sole-call rule reads the call its hook replaced out of. [fresh] holds the
     * prints of each wanted method's definitions that the clean build doesn't have; a definition
     * the clean build has body for body, a copy in another dex entry the patch left alone, isn't
     * checked again.
     */
    private static Map<String, List<String>> structuralPass(File apk, File clean, Set<String> wanted,
            Map<String, List<String>> fresh, List<Contract> contracts) throws Exception {
        Map<String, List<String>> out = new TreeMap<>();
        Map<String, List<String>> unchecked = new HashMap<>();
        for (Map.Entry<String, List<String>> e : fresh.entrySet()) unchecked.put(e.getKey(), new ArrayList<>(e.getValue()));
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        Map<String, List<String>> callSites = new LinkedHashMap<>();
        // first-call: the method, and the first call it makes on the class before it returns, or
        // an empty string when it makes none there.
        Map<String, String> firstCalls = new HashMap<>();
        Map<String, String> firstCallTargets = new HashMap<>();
        // first-call on-type-named: the method, and the first call it makes on any class, whose
        // class is held afterwards to the classes whose getTypeName() answers the type.
        Map<String, String> typedFirstCallTargets = new HashMap<>();
        Map<String, Set<String>> typeNamedClasses = new HashMap<>();
        // first-call outside: the method, and the class prefix its first call has to leave.
        Map<String, String> outsideFirstCallTargets = new HashMap<>();
        // start-call, next-call, sole-call, once-call and shared-call: for each rule, every method outside the
        // bundle's own code that loads all of its strings, with whether that method has the rule's shape. The
        // rules' own strings are the only ones collected, so a method is read once. A class-holding rule
        // takes the methods of each class whose methods load them between them, once the class is read.
        List<Contract> pickRules = new ArrayList<>();
        Map<Contract, List<Holder>> holders = new LinkedHashMap<>();
        Set<String> pickStrings = new HashSet<>();
        // A pooled rule's strings, and for each static (int)String pool answering one of them, the
        // numbers it answers them for.
        Set<String> pooledStrings = new HashSet<>();
        Map<String, Map<Integer, String>> pools = new HashMap<>();
        boolean classPicks = false;
        boolean retryPicks = false;
        Set<String> storyStoreMarkers = Set.of("pending_reel_seen_states_", "PendingReelSeenStateStore.deserializeFromDisk");
        Map<String, ClassDef> storyStores = new LinkedHashMap<>();
        // And every method outside the bundle's own code that calls such a rule's method, to say
        // where a hook went when it isn't in the method its rule picks, or went there as well.
        Map<String, List<String>> hookCallers = new HashMap<>();
        // no-call: the package prefix whose classes may call the method, and the methods of every
        // other class that do.
        Map<String, String> noCallInside = new HashMap<>();
        Map<String, List<String>> noCallSites = new LinkedHashMap<>();
        for (Contract contract : contracts) {
            if (contract.kind.equals("single-call")) callSites.put(contract.callee, new ArrayList<>());
            else if (contract.kind.equals("first-call")) firstCallTargets.put(contract.callee, contract.target);
            else if (contract.kind.equals(TYPED_FIRST_CALL)) {
                typedFirstCallTargets.put(contract.callee, contract.target);
                typeNamedClasses.put(contract.target, new TreeSet<>());
            } else if (contract.kind.equals(OUTSIDE_FIRST_CALL)) {
                outsideFirstCallTargets.put(contract.callee, contract.target);
            } else if (contract.kind.equals("no-call")) {
                noCallInside.put(contract.callee, contract.target);
                noCallSites.put(contract.callee, new ArrayList<>());
            } else {
                pickRules.add(contract);
                holders.put(contract, new ArrayList<>());
                pickStrings.addAll(contract.strings);
                if (contract.pooled) pooledStrings.addAll(contract.strings);
                hookCallers.put(contract.callee, new ArrayList<>());
                classPicks |= contract.byClass;
                retryPicks |= contract.kind.equals("retry-call");
            }
        }
        if (retryPicks) {
            classPicks = true;
            pickStrings.addAll(storyStoreMarkers);
        }
        TokenKinds tokenKinds = new TokenKinds(pickStrings);
        MultiDexContainer<? extends DexFile> container =
                DexFileFactory.loadDexContainer(apk, Opcodes.getDefault());
        if (!pooledStrings.isEmpty()) {
            for (String entry : container.getDexEntryNames()) {
                for (ClassDef cd : container.getEntry(entry).getDexFile().getClasses()) {
                    if (cd.getType().startsWith(OWN)) continue;
                    for (Method m : cd.getMethods()) {
                        Map<Integer, String> answers = poolAnswers(m, pooledStrings);
                        if (!answers.isEmpty()) pools.put(sig(cd, m), answers);
                    }
                }
            }
        }
        for (String entry : container.getDexEntryNames()) {
            for (ClassDef cd : container.getEntry(entry).getDexFile().getClasses()) {
                boolean picksHere = !pickRules.isEmpty() && !cd.getType().startsWith(OWN);
                List<ClassMethod> classMethods = picksHere && classPicks ? new ArrayList<>() : null;
                for (Method m : cd.getMethods()) {
                    String s = sig(cd, m);
                    List<String> left = wanted.contains(s) ? unchecked.get(s) : null;
                    if (left != null && left.remove(print(m, digest))) {
                        List<String> findings = structuralFindings(cd, m);
                        if (!findings.isEmpty()) out.computeIfAbsent(s, k -> new ArrayList<>()).addAll(findings);
                    }
                    String firstCallOn = firstCallTargets.get(s);
                    if (firstCallOn != null) firstCalls.put(s, firstCallBeforeReturn(m, firstCallOn));
                    if (typedFirstCallTargets.containsKey(s)) firstCalls.put(s, firstCallBeforeReturn(m, null));
                    String leaving = outsideFirstCallTargets.get(s);
                    if (leaving != null) firstCalls.put(s, firstCallOutside(m, leaving));
                    if (!typeNamedClasses.isEmpty()) recordTypeNamed(cd, m, typeNamedClasses);
                    if (picksHere) {
                        Set<String> asked = pools.isEmpty() ? null : new HashSet<>();
                        Set<String> held = recordHolders(s, m, pickRules, pickStrings, tokenKinds, pools, asked, holders);
                        if (classMethods != null) classMethods.add(new ClassMethod(s, m, held, asked));
                    }
                    if ((callSites.isEmpty() && noCallSites.isEmpty() && hookCallers.isEmpty())
                            || m.getImplementation() == null) continue;
                    for (Instruction i : m.getImplementation().getInstructions()) {
                        if (!(i instanceof ReferenceInstruction)) continue;
                        Reference r = ((ReferenceInstruction) i).getReference();
                        if (!(r instanceof MethodReference)) continue;
                        List<String> sites = callSites.get(r.toString());
                        if (sites != null) sites.add(s);
                        String inside = noCallInside.get(r.toString());
                        if (inside != null && !cd.getType().startsWith(inside)) noCallSites.get(r.toString()).add(s);
                        List<String> callers = hookCallers.get(r.toString());
                        if (callers != null && !cd.getType().startsWith(OWN) && !callers.contains(s)) callers.add(s);
                    }
                }
                if (classMethods != null) recordClassHolders(classMethods, pickRules, holders);
                if (retryPicks && classMethods != null) {
                    Set<String> loaded = new HashSet<>();
                    for (ClassMethod method : classMethods) if (method.held != null) loaded.addAll(method.held);
                    if (loaded.containsAll(storyStoreMarkers)) storyStores.put(cd.getType(), cd);
                }
            }
        }
        // The method each picking rule claims, its one holder of the rule's shape, by the method the
        // rule names. No rule counts another rule's claim for the same method as somewhere else the
        // hook went: the list ViewPager2 makes calls TabSwipe.input in both of its touch methods, each
        // claimed by a rule of its own told apart by the call it makes.
        Map<String, Map<Contract, String>> claims = new HashMap<>();
        for (Contract contract : pickRules) {
            List<String> shaped = new ArrayList<>();
            for (Holder holder : holders.get(contract)) if (holder.shaped) shaped.add(holder.method);
            if (shaped.size() == 1) claims.computeIfAbsent(contract.callee, k -> new LinkedHashMap<>()).put(contract, shaped.get(0));
        }
        List<String> contractFindings = new ArrayList<>();
        for (Contract contract : contracts) {
            if (contract.picks()) {
                Set<String> claimedByOthers = new HashSet<>();
                for (Map.Entry<Contract, String> claim : claims.getOrDefault(contract.callee, Map.of()).entrySet()) {
                    if (claim.getKey() != contract) claimedByOthers.add(claim.getValue());
                }
                checkPicked(contract, holders.get(contract), hookCallers.get(contract.callee), claimedByOthers, clean,
                        storyStores, contractFindings);
                continue;
            }
            if (contract.kind.equals("no-call")) {
                List<String> left = noCallSites.get(contract.callee);
                System.out.println("[diff] contract no-call " + contract.callee + " outside " + contract.target + ": "
                        + left.size() + " call site" + (left.size() == 1 ? "" : "s")
                        + (left.isEmpty() ? "" : ", in " + String.join(", ", left)));
                if (!left.isEmpty()) {
                    contractFindings.add("contract: " + contract.callee + " is still called outside "
                            + contract.target + ", in " + String.join(", ", left));
                }
                continue;
            }
            if (contract.kind.equals("first-call")) {
                String call = firstCalls.get(contract.callee);
                String rule = "contract first-call " + contract.callee;
                if (call == null) {
                    System.out.println("[diff] " + rule + ": not in the APK");
                    contractFindings.add("contract: " + contract.callee + " is not in the APK, so nothing calls "
                            + contract.target + " from it");
                } else if (call.isEmpty()) {
                    System.out.println("[diff] " + rule + ": no call on " + contract.target + " before its first return");
                    contractFindings.add("contract: " + contract.callee + " returns before it calls a method of "
                            + contract.target + " that takes no arguments, so the patch didn't fill it");
                } else {
                    System.out.println("[diff] " + rule + ": calls " + call + " before its first return");
                }
                continue;
            }
            if (contract.kind.equals(OUTSIDE_FIRST_CALL)) {
                String call = firstCalls.get(contract.callee);
                String rule = "contract first-call " + contract.callee + " outside " + contract.target;
                if (call == null) {
                    System.out.println("[diff] " + rule + ": not in the APK");
                    contractFindings.add("contract: " + contract.callee + " is not in the APK, so nothing outside "
                            + contract.target + " is called from it");
                } else if (call.isEmpty()) {
                    System.out.println("[diff] " + rule + ": no call outside it before its first return");
                    contractFindings.add("contract: " + contract.callee + " returns before it calls a method outside "
                            + contract.target + ", so the patch didn't fill it");
                } else {
                    System.out.println("[diff] " + rule + ": calls " + call + " before its first return");
                }
                continue;
            }
            if (contract.kind.equals(TYPED_FIRST_CALL)) {
                String call = firstCalls.get(contract.callee);
                Set<String> named = typeNamedClasses.get(contract.target);
                String rule = "contract first-call " + contract.callee + " on-type-named " + contract.target;
                String owner = call == null || call.isEmpty() ? null : call.substring(0, call.indexOf("->"));
                if (named.size() != 1) {
                    System.out.println("[diff] " + rule + ": " + named.size() + " classes answer it");
                    contractFindings.add("contract: " + named.size() + " classes answer getTypeName() with \""
                            + contract.target + "\", and exactly one must" + (named.isEmpty() ? "" : ": " + String.join(", ", named)));
                } else if (call == null) {
                    System.out.println("[diff] " + rule + ": not in the APK");
                    contractFindings.add("contract: " + contract.callee + " is not in the APK, so nothing calls "
                            + named.iterator().next() + " from it");
                } else if (owner == null) {
                    System.out.println("[diff] " + rule + ": no call before its first return");
                    contractFindings.add("contract: " + contract.callee + " returns before it calls a method of "
                            + named.iterator().next() + " that takes no arguments, so the patch didn't fill it");
                } else if (!named.contains(owner)) {
                    System.out.println("[diff] " + rule + ": calls " + call + ", not a method of " + named.iterator().next());
                    contractFindings.add("contract: " + contract.callee + " calls " + call + " first, not a method of "
                            + named.iterator().next() + ", the class answering \"" + contract.target + "\"");
                } else {
                    System.out.println("[diff] " + rule + ": calls " + call + " before its first return");
                }
                continue;
            }
            List<String> sites = callSites.get(contract.callee);
            System.out.println("[diff] contract " + contract.callee + ": " + sites.size() + " call site"
                    + (sites.size() == 1 ? "" : "s") + (sites.isEmpty() ? "" : ", in " + String.join(", ", sites)));
            if (sites.size() != 1) {
                contractFindings.add("contract: " + contract.callee + " has " + sites.size()
                        + " call sites, and must have exactly one, in " + contract.target
                        + (sites.isEmpty() ? "" : ": " + String.join(", ", sites)));
            } else if (!callerNamed(sites.get(0), contract.target)) {
                contractFindings.add("contract: " + contract.callee + " is called from " + sites.get(0)
                        + ", not from " + contract.target);
            }
        }
        if (!contractFindings.isEmpty()) out.put("contract", contractFindings);
        return out;
    }

    /** Whether a call site's method is named by a single-call rule's name, or by one of its names joined by |. */
    private static boolean callerNamed(String site, String names) {
        for (String name : names.split("\\|")) {
            if (site.contains("->" + name + "(")) return true;
        }
        return false;
    }

    /** Where a method calls a start-call rule's method: not at all, first thing, or later. */
    private static final int NOT_CALLED = 0;
    private static final int LATER = 1;
    private static final int FIRST = 2;

    /**
     * A method outside the bundle's own code that loads every string of a start-call, next-call,
     * sole-call, once-call or shared-call rule, or for a class-holding rule a method with code of a
     * class whose methods load them between them that has the rule's shape or loads them all itself:
     * its signature, whether it has the rule's shape, and the method itself, which the rule reads
     * again once it knows which one it picked.
     */
    private static final class Holder {
        final String method;
        final boolean shaped;
        final Method m;

        Holder(String method, boolean shaped, Method m) {
            this.method = method;
            this.shaped = shaped;
            this.m = m;
        }
    }

    /**
     * One method of a class being read: its signature, the method, what recordHolders found it loads
     * itself, and what it asks a string pool for (null when no rule is pooled).
     */
    private static final class ClassMethod {
        final String sig;
        final Method m;
        final Set<String> held;
        final Set<String> asked;

        ClassMethod(String sig, Method m, Set<String> held, Set<String> asked) {
            this.sig = sig;
            this.m = m;
            this.held = held;
            this.asked = asked;
        }
    }

    /** What a literal token of a rule is written with: this, then the value in hex. */
    static final String LITERAL_PREFIX = "const:0x";

    /** Redex's class names, which change from one build to the next. */
    private static final java.util.regex.Pattern REDEX_CLASS = java.util.regex.Pattern.compile("LX/[0-9A-Za-z_$]+;");
    private static final Map<String, String> WILDCARDED = new HashMap<>();

    /**
     * A field or method reference with Redex's class names written LX/*; and, for a member of such
     * a class, its name written *: what a rule token can say about a member whose names change
     * from one build to the next while its types stay. Anything else stays as it is.
     */
    static String wildcarded(String reference) {
        if (!reference.contains("LX/")) return reference;
        String known = WILDCARDED.get(reference);
        if (known != null) return known;
        int arrow = reference.indexOf("->");
        int open = reference.indexOf('(', arrow);
        int colon = reference.lastIndexOf(':');
        String owner = reference.substring(0, arrow);
        String general;
        if (open > 0) {
            String name = reference.substring(arrow + 2, open);
            general = redexWildcarded(owner) + "->" + (owner.startsWith("LX/") ? "*" : name)
                    + redexWildcarded(reference.substring(open));
        } else {
            String name = reference.substring(arrow + 2, colon);
            general = redexWildcarded(owner) + "->" + (owner.startsWith("LX/") ? "*" : name) + ":"
                    + redexWildcarded(reference.substring(colon + 1));
        }
        WILDCARDED.put(reference, general);
        return general;
    }

    /**
     * The same with the member's name kept: a reference to a member of a Redex class written
     * LX/*; with its own name, for a name Redex keeps from one build to the next, such as a
     * lambda's {@code $t} or a field its build numbers the same.
     */
    static String ownerWildcarded(String reference) {
        return reference.contains("LX/") ? redexWildcarded(reference) : reference;
    }

    private static String redexWildcarded(String text) {
        return REDEX_CLASS.matcher(text).replaceAll("LX/*;");
    }

    /**
     * The token a literal instruction is held by: {@code const:0x} and the value in hex, as an
     * unsigned 32-bit value for a narrow constant and an unsigned 64-bit one for a wide one. Null
     * for an instruction that is no literal.
     */
    static String literalToken(Instruction i) {
        if (!(i instanceof WideLiteralInstruction)) return null;
        // dexlib2's narrow literals are wide ones too (const/16 and const-wide/16 even share a format),
        // so the opcode says which this is. Read as wide, a negative narrow one came out sign-extended.
        long value = ((WideLiteralInstruction) i).getWideLiteral();
        return LITERAL_PREFIX + Long.toHexString(i.getOpcode().setsWideRegister() ? value : value & 0xffffffffL);
    }

    /**
     * What the rules' tokens ask a method to hold besides a string or a field: a literal, a method
     * it calls, or a reference written with Redex's names wildcarded. Worked out once, so a method
     * is only read for the kinds some rule uses.
     */
    private static final class TokenKinds {
        final boolean literals;
        final boolean references;
        final boolean wildcards;

        TokenKinds(Set<String> tokens) {
            boolean literals = false;
            boolean references = false;
            boolean wildcards = false;
            for (String token : tokens) {
                if (token.startsWith(LITERAL_PREFIX)) literals = true;
                if (token.contains("->") && token.indexOf('(') > token.indexOf("->")) references = true;
                if (token.contains("LX/*;") || token.contains("->*")) wildcards = true;
            }
            this.literals = literals;
            this.references = references;
            this.wildcards = wildcards;
        }
    }

    /**
     * Adds [m] to each holding rule whose strings it loads, every one of them, a field reference by
     * reading or writing the field, a literal by loading it, a method reference by calling it, a
     * reference written with wildcards by a member such a reference matches, and for a pooled rule
     * a string it asks one of [pools] for, which go into [asked]. Answers what it loads of [wanted]
     * itself, or null for none.
     */
    private static Set<String> recordHolders(String s, Method m, List<Contract> rules, Set<String> wanted,
            TokenKinds kinds, Map<String, Map<Integer, String>> pools, Set<String> asked,
            Map<Contract, List<Holder>> holders) {
        if (m.getImplementation() == null) return null;
        Set<String> held = null;
        if (asked != null) asked.addAll(poolAsks(m, pools));
        for (Instruction i : m.getImplementation().getInstructions()) {
            if (kinds.literals) {
                String literal = literalToken(i);
                if (literal != null && wanted.contains(literal)) {
                    if (held == null) held = new HashSet<>();
                    held.add(literal);
                }
            }
            if (!(i instanceof ReferenceInstruction)) continue;
            Reference r = ((ReferenceInstruction) i).getReference();
            boolean invoke = r instanceof MethodReference && i.getOpcode().name.startsWith("invoke");
            String loaded = r instanceof StringReference ? ((StringReference) r).getString()
                    : r instanceof FieldReference || invoke && kinds.references ? r.toString() : null;
            if (loaded != null && wanted.contains(loaded)) {
                if (held == null) held = new HashSet<>();
                held.add(loaded);
            }
            if (kinds.wildcards && (r instanceof FieldReference || invoke)) {
                String general = wildcarded(r.toString());
                if (!general.equals(loaded) && wanted.contains(general)) {
                    if (held == null) held = new HashSet<>();
                    held.add(general);
                }
                String named = ownerWildcarded(r.toString());
                if (!named.equals(loaded) && !named.equals(general) && wanted.contains(named)) {
                    if (held == null) held = new HashSet<>();
                    held.add(named);
                }
            }
        }
        if (held == null && (asked == null || asked.isEmpty())) return null;
        for (Contract rule : rules) {
            if (!rule.byClass && loadsAll(rule, held, asked)) holders.get(rule).add(new Holder(s, rule.hasShape(m), m));
        }
        return held;
    }

    /** Whether [held], or for a pooled rule [held] and [asked] between them, take in every one of [rule]'s strings. */
    private static boolean loadsAll(Contract rule, Set<String> held, Set<String> asked) {
        for (String s : rule.strings) {
            if ((held == null || !held.contains(s)) && (!rule.pooled || asked == null || !asked.contains(s))) return false;
        }
        return true;
    }

    /**
     * The string [call] asks one of [pools] for, an invoke-static of the pool on one register that
     * [before] puts a number in, or null when it isn't such an ask or the pool answers that number
     * with no string a pooled rule names.
     */
    private static String pooledString(Instruction before, Instruction call, Map<String, Map<Integer, String>> pools) {
        if (call.getOpcode() != Opcode.INVOKE_STATIC || !(before instanceof NarrowLiteralInstruction)
                || !(before instanceof OneRegisterInstruction)) return null;
        FiveRegisterInstruction invoke = (FiveRegisterInstruction) call;
        if (invoke.getRegisterCount() != 1 || invoke.getRegisterC() != ((OneRegisterInstruction) before).getRegisterA()) return null;
        Map<Integer, String> answers = pools.get(((ReferenceInstruction) call).getReference().toString());
        return answers == null ? null : answers.get(((NarrowLiteralInstruction) before).getNarrowLiteral());
    }

    /**
     * The strings [m] asks one of [pools] for: each pool call's number put in by the instruction
     * just before it, or by the one just before a goto landing on it, as the patches' poolAsks reads
     * them, where branches share one ask (0B9P.A0Y on 459's 386513438 loads the unlike tap's number
     * and jumps to the call it asks for the like tap's with).
     */
    private static Set<String> poolAsks(Method m, Map<String, Map<Integer, String>> pools) {
        Set<String> asked = new HashSet<>();
        List<Instruction> code = new ArrayList<>();
        for (Instruction i : m.getImplementation().getInstructions()) code.add(i);
        Map<Integer, Integer> at = new HashMap<>();
        int[] address = new int[code.size()];
        int units = 0;
        for (int i = 0; i < code.size(); i++) {
            address[i] = units;
            at.put(units, i);
            units += code.get(i).getCodeUnits();
        }
        for (int i = 1; i < code.size(); i++) {
            Instruction step = code.get(i);
            Opcode op = step.getOpcode();
            Instruction call = step;
            if (op == Opcode.GOTO || op == Opcode.GOTO_16 || op == Opcode.GOTO_32) {
                Integer target = at.get(address[i] + ((OffsetInstruction) step).getCodeOffset());
                if (target == null) continue;
                call = code.get(target);
            }
            String pooled = pooledString(code.get(i - 1), call, pools);
            if (pooled != null) asked.add(pooled);
        }
        return asked;
    }

    /**
     * The numbers a static (int)String pool answers with one of [wanted], read off its switches: the
     * first switch whose case for a number loads a string decides it. Empty for any other method.
     */
    private static Map<Integer, String> poolAnswers(Method m, Set<String> wanted) {
        Map<Integer, String> answers = new HashMap<>();
        if (!AccessFlags.STATIC.isSet(m.getAccessFlags()) || !m.getReturnType().equals("Ljava/lang/String;")
                || m.getParameterTypes().size() != 1 || !m.getParameterTypes().get(0).toString().equals("I")
                || m.getImplementation() == null) return answers;
        List<Instruction> code = new ArrayList<>();
        for (Instruction i : m.getImplementation().getInstructions()) code.add(i);
        Map<Integer, Integer> at = new HashMap<>();
        int[] address = new int[code.size()];
        int units = 0;
        for (int i = 0; i < code.size(); i++) {
            address[i] = units;
            at.put(units, i);
            units += code.get(i).getCodeUnits();
        }
        Set<Integer> answered = new HashSet<>();
        for (int i = 0; i < code.size(); i++) {
            Instruction sw = code.get(i);
            if (sw.getOpcode() != Opcode.PACKED_SWITCH && sw.getOpcode() != Opcode.SPARSE_SWITCH) continue;
            Integer payload = at.get(address[i] + ((OffsetInstruction) sw).getCodeOffset());
            if (payload == null || !(code.get(payload) instanceof SwitchPayload)) continue;
            for (SwitchElement element : ((SwitchPayload) code.get(payload)).getSwitchElements()) {
                Integer load = at.get(address[i] + element.getOffset());
                if (load == null) continue;
                Instruction loaded = code.get(load);
                if (loaded.getOpcode() != Opcode.CONST_STRING && loaded.getOpcode() != Opcode.CONST_STRING_JUMBO) continue;
                if (!answered.add(element.getKey())) continue;
                String value = ((StringReference) ((ReferenceInstruction) loaded).getReference()).getString();
                if (wanted.contains(value)) answers.put(element.getKey(), value);
            }
        }
        return answers;
    }

    /**
     * For each class-holding rule whose strings [methods], one class's, load between them: adds every
     * one of them with code that has the rule's shape, which the rule picks its method among, or
     * loads every string itself, which a start-call or shared-call rule looks for its hook in as a
     * holding rule does.
     */
    private static void recordClassHolders(List<ClassMethod> methods, List<Contract> rules,
            Map<Contract, List<Holder>> holders) {
        Set<String> together = new HashSet<>();
        Set<String> askedTogether = new HashSet<>();
        for (ClassMethod method : methods) {
            if (method.held != null) together.addAll(method.held);
            if (method.asked != null) askedTogether.addAll(method.asked);
        }
        if (together.isEmpty() && askedTogether.isEmpty()) return;
        for (Contract rule : rules) {
            if (!rule.byClass || !loadsAll(rule, together, askedTogether)) continue;
            for (ClassMethod method : methods) {
                if (method.m.getImplementation() == null) continue;
                boolean shaped = rule.hasShape(method.m);
                if (shaped || loadsAll(rule, method.held, method.asked)) {
                    holders.get(rule).add(new Holder(method.sig, shaped, method.m));
                }
            }
        }
    }

    /**
     * Holds a start-call, next-call, sole-call, once-call or shared-call rule to the patched APK.
     * Exactly one of [holders] has the rule's shape, and it calls the rule's method; [callers] are the
     * host methods that call that method anywhere, and [claimed] the methods other rules for that
     * method pick. Then each kind asks its own questions: start-call that no other holder calls it,
     * leaving out the claimed ones, and that the call comes first; shared-call the same about other
     * holders, and that the method calls it once there, or as many times as the rule's sites says;
     * once-call that no other host method calls it, leaving out the claimed ones, and that the method calls it once there, or as
     * many times as sites says; next-call that it's the method's one call there, right after the call it pairs
     * with and on the same register; sole-call that it's the method's one call, that the call it
     * stands in for is gone, and that it reads what that call read in [clean], or with sites each
     * that it's called once for each such call there, each reading what its own read. A class-holding rule
     * is asked the same once its method is picked.
     */
    private static void checkPicked(Contract contract, List<Holder> holders, List<String> callers, Set<String> claimed,
            File clean, Map<String, ClassDef> storyStores, List<String> findings) throws Exception {
        String rule = "contract " + contract.rule();
        String held = describePicked(contract, false);
        List<String> shaped = new ArrayList<>();
        Holder only = null;
        for (Holder holder : holders) {
            if (!holder.shaped) continue;
            shaped.add(holder.method);
            only = holder;
        }
        if (shaped.size() != 1) {
            // None, and the method moved, lost a string or no longer makes the rule's call; several,
            // and the rule can't tell the right one from the others, so a hook in any of them would pass.
            System.out.println("[diff] " + rule + ": " + shaped.size() + " methods answer it" + named(shaped));
            findings.add("contract: " + shaped.size() + " methods " + describePicked(contract, true) + ", and exactly one"
                    + " must, so the rule can't say which one calls " + contract.callee + named(shaped));
            return;
        }
        List<Instruction> body = instructions(only.m);
        if (contract.kind.equals("story-loop-call")) {
            if (safeStoryLoopCall(only.m, contract.callee)) {
                System.out.println("[diff] " + rule + ": guard invokes native loop check on {p0 .. p1} in " + only.method);
            } else {
                System.out.println("[diff] " + rule + ": unproved native loop call in " + only.method);
                findings.add("contract: " + contract.callee + " in " + only.method
                        + " must be the guard's invoke-direct/range {p0 .. p1}, with the stock call preserved");
            }
            return;
        }
        List<Integer> sites = callSites(body, contract.callee);
        // Where else the hook went. A start-call or shared-call rule looks among the methods holding
        // its strings, since Hushfacebook's two tray rules sent the same call to two adapters and
        // HushGram's two link parsers pass their links through the same filter; a class-holding one
        // among those that hold them all themselves, so the one guard Instagram's batch of watched
        // reels puts in each of its record methods passes. A holder another rule for the same call
        // picks is that rule's to check. A next-call, sole-call or once-call hook belongs to one
        // method, so a call in any other host method is one too many, unless another rule for the
        // same call picks that method: HushGram's hidden like count hook goes in seven row methods,
        // each held to one call by a rule of its own, and a call in an eighth still fails all seven.
        List<String> elsewhere = new ArrayList<>();
        if (contract.kind.equals("start-call") || contract.kind.equals("shared-call")) {
            for (Holder holder : holders) {
                if (holder != only && !elsewhere.contains(holder.method) && !claimed.contains(holder.method)
                        && !callSites(instructions(holder.m), contract.callee).isEmpty()) elsewhere.add(holder.method);
            }
        } else {
            for (String caller : callers) {
                if (!caller.equals(only.method) && !claimed.contains(caller)) elsewhere.add(caller);
            }
        }
        if (sites.isEmpty()) {
            System.out.println("[diff] " + rule + ": not called in " + only.method
                    + (callers.isEmpty() ? "" : "; called in " + String.join(", ", callers)));
            findings.add("contract: " + contract.callee + " is not called in " + only.method
                    + ", the one method " + held
                    + (callers.isEmpty() ? "" : "; the host methods that call it: " + String.join(", ", callers)));
        } else if (!elsewhere.isEmpty()) {
            System.out.println("[diff] " + rule + ": called in " + only.method + " and in " + String.join(", ", elsewhere));
            findings.add("contract: " + contract.callee + " is called in " + String.join(", ", elsewhere)
                    + " as well as in " + only.method + ", the one method " + held);
        } else if (contract.kind.equals("start-call")) {
            if (callOf(only.m, contract.callee) != FIRST) {
                System.out.println("[diff] " + rule + ": not first in " + only.method);
                findings.add("contract: " + contract.callee + " is called in " + only.method
                        + ", but after a call, branch, switch, return or throw, not first");
            } else {
                System.out.println("[diff] " + rule + ": first in " + only.method);
            }
        } else if (contract.sites == SITES_RETURNS) {
            String missed = beforeEachReturn(body, sites);
            if (missed != null) {
                System.out.println("[diff] " + rule + ": " + sites.size() + " call sites in " + only.method + ", " + missed);
                findings.add("contract: " + contract.callee + " has " + sites.size() + (sites.size() == 1 ? " call site" : " call sites")
                        + " in " + only.method + ", and must be called once right before each return: " + missed);
            } else {
                System.out.println("[diff] " + rule + ": before each of " + sites.size() + " returns in " + only.method);
            }
        } else if (contract.sites != SITES_EACH && sites.size() != contract.sites) {
            System.out.println("[diff] " + rule + ": " + sites.size() + " call sites in " + only.method);
            findings.add("contract: " + contract.callee + " has " + sites.size() + (sites.size() == 1 ? " call site" : " call sites")
                    + " in " + only.method + ", and must have exactly " + (contract.sites == 1 ? "one" : String.valueOf(contract.sites)));
        } else if (contract.kind.equals("retry-call")) {
            if (safeRetrySelection(only.m, sites.get(0), storyStores)) {
                System.out.println("[diff] " + rule + ": selects before claim with a null "
                        + (only.m.getParameterTypes().isEmpty() ? "snapshot-loop backedge" : "return to the loop") + " in " + only.method);
            } else {
                findings.add("contract: " + contract.callee + " in " + only.method
                        + " must select its local batch before claim and take the typed null snapshot-loop backedge without mutation");
            }
        } else if (contract.kind.equals("once-call") || contract.kind.equals("shared-call")) {
            System.out.println("[diff] " + rule + ": " + (contract.sites == 1 ? "once" : contract.sites + " times") + " in " + only.method);
        } else if (contract.kind.equals("next-call")) {
            int at = sites.get(0);
            Instruction before = at == 0 ? null : body.get(at - 1);
            String previous = before != null && before.getOpcode().name.startsWith("invoke")
                    && before instanceof ReferenceInstruction ? ((ReferenceInstruction) before).getReference().toString() : null;
            int register = firstRegister(body.get(at));
            int previousRegister = before == null ? -1 : firstRegister(before);
            if (previous == null || !previous.matches(callPattern(contract.after))) {
                System.out.println("[diff] " + rule + ": after " + (previous == null ? "no call" : previous) + " in " + only.method);
                findings.add("contract: " + contract.callee + " is called in " + only.method
                        + ", but not right after " + contract.after);
            } else if (previousRegister != register) {
                System.out.println("[diff] " + rule + ": on v" + register + ", after a call on v" + previousRegister
                        + " in " + only.method);
                findings.add("contract: " + contract.callee + " is called in " + only.method + " on v" + register
                        + ", not on v" + previousRegister + ", the register " + contract.after + " is made on");
            } else {
                System.out.println("[diff] " + rule + ": right after it on v" + register + " in " + only.method);
            }
        } else if (!callSites(body, contract.replaced).isEmpty()) {
            System.out.println("[diff] " + rule + ": " + only.method + " still calls " + contract.replaced);
            findings.add("contract: " + only.method + " still calls " + contract.replaced + ", which "
                    + contract.callee + " stands in for");
        } else if (contract.sites == SITES_EACH) {
            // Each call the hook makes, in order, against the clean build's calls it took the place
            // of there, in theirs: as many, each on the same registers in the same order.
            List<List<Integer>> hooks = new ArrayList<>();
            for (int at : sites) hooks.add(callRegisters(body.get(at)));
            List<List<Integer>> was = cleanCallRegisters(clean, only.method, contract.replaced);
            List<String> hookText = new ArrayList<>();
            for (List<Integer> registers : hooks) hookText.add(registerList(registers));
            List<String> wasText = new ArrayList<>();
            for (List<Integer> registers : was) wasText.add(registerList(registers));
            if (was.equals(hooks)) {
                System.out.println("[diff] " + rule + ": in place of each of " + was.size() + " on "
                        + String.join("; ", hookText) + " in " + only.method);
            } else {
                String there = was.isEmpty() ? "not at all" : was.size() + " times, on " + String.join("; ", wasText);
                System.out.println("[diff] " + rule + ": " + hooks.size() + " times on " + String.join("; ", hookText)
                        + " in " + only.method + ", where the clean build calls it " + there);
                findings.add("contract: " + contract.callee + " is called in " + only.method + " " + hooks.size()
                        + " times, on " + String.join("; ", hookText) + ", but the clean build calls "
                        + contract.replaced + " there " + there);
            }
        } else {
            // What the hook reads, against what the call it took the place of read in the clean
            // build: the one such call there, on the same registers in the same order.
            List<Integer> hook = callRegisters(body.get(sites.get(0)));
            List<List<Integer>> was = cleanCallRegisters(clean, only.method, contract.replaced);
            if (was.size() == 1 && was.get(0).equals(hook)) {
                System.out.println("[diff] " + rule + ": in place of it on " + registerList(hook) + " in " + only.method);
            } else {
                String there = was.size() == 1 ? "on " + registerList(was.get(0)) : was.size() + " times, not once";
                System.out.println("[diff] " + rule + ": on " + registerList(hook) + " in " + only.method
                        + ", where the clean build calls it " + there);
                findings.add("contract: " + contract.callee + " is called in " + only.method + " on "
                        + registerList(hook) + ", but the clean build calls " + contract.replaced + " there " + there);
            }
        }
    }

    /** The guard's exact native owner, opcode and two adjacent parameter words, plus the stock ask. */
    private static boolean safeStoryLoopCall(Method method, String callee) {
        List<Instruction> body = instructions(method);
        // 450 and 451 hand the handler the finished item as an Object, which it casts right after the
        // guard. 452's handler takes the story item itself, so nothing is cast after the guard returns.
        boolean typed = method.getParameterTypes().equals(List.of("Lcom/instagram/model/reels/ReelItem;"));
        Opcode[] guard = { Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IF_NEZ,
                Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT, Opcode.IF_EQZ, Opcode.CHECK_CAST,
                Opcode.INVOKE_DIRECT_RANGE, Opcode.MOVE_RESULT, Opcode.IF_NEZ, Opcode.RETURN_VOID };
        Opcode[] prefix = typed ? guard : Arrays.copyOf(guard, guard.length + 1);
        if (!typed) prefix[guard.length] = Opcode.CHECK_CAST;
        if (AccessFlags.STATIC.isSet(method.getAccessFlags()) || !(typed || method.getParameterTypes().equals(List.of("Ljava/lang/Object;")))
                || !method.getReturnType().equals("V") || body.size() < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) if (body.get(i).getOpcode() != prefix[i]) return false;
        MethodReference check = calledMethod(body.get(7));
        // A rule may leave the native check's name as * where Instagram renamed it between builds; its
        // class, parameters, return, registers and the two call sites are checked all the same.
        if (check != null && callee.contains("->*(")) callee = callee.replace("->*(", "->" + check.getName() + "(");
        int self = method.getImplementation().getRegisterCount() - 2;
        if (check == null || !check.toString().equals(callee) || !check.getDefiningClass().equals(method.getDefiningClass())
                || !check.getReturnType().equals("Z") || !check.getParameterTypes().equals(List.of("Lcom/instagram/model/reels/ReelItem;"))
                || !Arrays.equals(invokeRegisters(body.get(7)), new int[] { self, self + 1 })
                || retryRegister(body.get(6)) != self + 1 || !referenceAt(body.get(6)).equals(check.getParameterTypes().get(0))
                || callSites(body, callee).size() != 2) return false;
        return true;
    }

    /** Exactly the emitted six-instruction cancellation, before native ownership or request creation. */
    private static boolean safeRetrySelection(Method method, int at, Map<String, ClassDef> storyStores) {
        if (method.getParameterTypes().equals(List.of("Ljava/lang/String;", "Ljava/lang/Object;"))) {
            return safeStepSelection(method, at, storyStores);
        }
        List<Instruction> body = instructions(method);
        if (AccessFlags.STATIC.isSet(method.getAccessFlags()) || !method.getParameterTypes().isEmpty()
                || !method.getReturnType().equals("V") || at < 5 || at + 8 >= body.size()) return false;
        Opcode[] expected = { Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT, Opcode.IF_EQZ,
                Opcode.INSTANCE_OF, Opcode.IF_EQZ, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT_OBJECT,
                Opcode.IF_NEZ, Opcode.GOTO, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT, Opcode.IF_EQZ,
                Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT };
        for (int i = 0; i < expected.length; i++) if (body.get(at - 5 + i).getOpcode() != expected[i]) return false;
        int self = method.getImplementation().getRegisterCount() - 1;
        int batch = retryRegister(body.get(at + 1));
        int scratch = retryRegister(body.get(at - 2));
        TwoRegisterInstruction type = (TwoRegisterInstruction) body.get(at - 2);
        String store = ((ReferenceInstruction) type).getReference().toString();
        if (!soleStoryStore(method, store, storyStores)) return false;
        if (type.getRegisterB() != self || scratch == self || scratch == batch || batch == self || store.equals(method.getDefiningClass()) || store.startsWith(OWN)
                || !Arrays.equals(invokeRegisters(body.get(at)), new int[] { self, batch })
                || retryRegister(body.get(at - 1)) != scratch || retryRegister(body.get(at + 2)) != batch
                || retryRegister(body.get(at - 4)) != batch || retryRegister(body.get(at - 3)) != batch) return false;
        MethodReference lookup = calledMethod(body.get(at - 5));
        MethodReference claim = calledMethod(body.get(at + 4));
        MethodReference builder = calledMethod(body.get(at + 7));
        if (!nativeRetryCall(lookup, method, "Ljava/lang/Object;", "Ljava/lang/String;")
                || !nativeRetryCall(claim, method, "Z", "Ljava/lang/String;")
                || builder == null || !builder.getDefiningClass().equals(method.getDefiningClass())
                || !builder.getParameterTypes().equals(List.of("Ljava/lang/Object;")) || !builder.getReturnType().startsWith("L")) return false;
        int[] claimed = invokeRegisters(body.get(at + 4));
        if (claimed.length != 2 || claimed[0] != self || !Arrays.equals(invokeRegisters(body.get(at - 5)), claimed)
                || !Arrays.equals(invokeRegisters(body.get(at + 7)), new int[] { self, batch })
                || retryRegister(body.get(at + 6)) != retryRegister(body.get(at + 5))) return false;
        Layout layout = new Layout(method.getImplementation());
        int loop = branchIndex(layout, at + 3);
        if (loop < 0 || loop >= at - 5 || !"Ljava/util/Iterator;->hasNext()Z".equals(referenceAt(body.get(loop)))
                || branchIndex(layout, at - 3) != loop || branchIndex(layout, at + 6) != loop
                || branchIndex(layout, at - 1) != at + 4 || branchIndex(layout, at + 2) != at + 4
                || callSites(body, "Ljava/util/Iterator;->hasNext()Z").size() != 1) return false;
        int[] iterator = invokeRegisters(body.get(loop));
        if (iterator.length != 1 || new HashSet<>(List.of(self, batch, scratch, claimed[1], iterator[0])).size() != 5
                || List.of(self, batch, claimed[1], iterator[0]).contains(retryRegister(body.get(at + 5)))) return false;
        for (int i = 0; i < body.size(); i++) {
            int target = branchIndex(layout, i);
            if (target >= at - 1 && target <= at + 7 && i != at - 1 && i != at + 2) return false;
        }
        return true;
    }

    /**
     * 456's outlined step (00F8.A0Q(String, Object)V on 386214574), which its synchronized loop calls
     * for each pending item it looks up: the same cancellation before the claim, where a held story
     * returns to the loop. Before it the step checks its key and copies the key and itself for the
     * request's callback. The selected local reaches the builder, and no branch bypasses selection.
     */
    private static boolean safeStepSelection(Method method, int at, Map<String, ClassDef> storyStores) {
        List<Instruction> body = instructions(method);
        if (AccessFlags.STATIC.isSet(method.getAccessFlags()) || !method.getReturnType().equals("V") || at != 5
                || at + 9 >= body.size() || !method.getImplementation().getTryBlocks().isEmpty()) return false;
        Opcode[] expected = { Opcode.MOVE_OBJECT, Opcode.INVOKE_STATIC, Opcode.MOVE_OBJECT,
                Opcode.INSTANCE_OF, Opcode.IF_EQZ, Opcode.INVOKE_STATIC, Opcode.MOVE_RESULT_OBJECT,
                Opcode.IF_NEZ, Opcode.GOTO, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT, Opcode.IF_EQZ,
                Opcode.MOVE_OBJECT, Opcode.INVOKE_VIRTUAL, Opcode.MOVE_RESULT_OBJECT };
        for (int i = 0; i < expected.length; i++) if (body.get(at - 5 + i).getOpcode() != expected[i]) return false;
        int self = method.getImplementation().getRegisterCount() - 3;
        int key = self + 1;
        int batch = self + 2;
        List<Integer> owned = List.of(self, key, batch);
        TwoRegisterInstruction type = (TwoRegisterInstruction) body.get(at - 2);
        int scratch = type.getRegisterA();
        String store = ((ReferenceInstruction) type).getReference().toString();
        if (type.getRegisterB() != self || owned.contains(scratch) || store.equals(method.getDefiningClass()) || store.startsWith(OWN)
                || !soleStoryStore(method, store, storyStores)
                || owned.contains(retryRegister(body.get(at - 5))) || owned.contains(retryRegister(body.get(at - 3)))
                || owned.contains(retryRegister(body.get(at + 7))) || owned.contains(retryRegister(body.get(at + 5)))
                || !Arrays.equals(invokeRegisters(body.get(at - 4)), new int[] { key })
                || !Arrays.equals(invokeRegisters(body.get(at)), new int[] { self, batch })
                || retryRegister(body.get(at - 1)) != scratch || retryRegister(body.get(at + 1)) != batch
                || retryRegister(body.get(at + 2)) != batch || retryRegister(body.get(at + 6)) != retryRegister(body.get(at + 5))) return false;
        MethodReference claim = calledMethod(body.get(at + 4));
        MethodReference builder = calledMethod(body.get(at + 8));
        if (!nativeRetryCall(claim, method, "Z", "Ljava/lang/String;")
                || !Arrays.equals(invokeRegisters(body.get(at + 4)), new int[] { self, key })
                || builder == null || !builder.getDefiningClass().equals(method.getDefiningClass())
                || !builder.getParameterTypes().equals(List.of("Ljava/lang/Object;")) || !builder.getReturnType().startsWith("L")
                || !Arrays.equals(invokeRegisters(body.get(at + 8)), new int[] { self, batch })) return false;
        Layout layout = new Layout(method.getImplementation());
        int end = branchIndex(layout, at + 3);
        if (end <= at + 9 || body.get(end).getOpcode() != Opcode.RETURN_VOID || branchIndex(layout, at + 6) != end
                || branchIndex(layout, at - 1) != at + 4 || branchIndex(layout, at + 2) != at + 4) return false;
        for (int i = 0; i < body.size(); i++) {
            int target = branchIndex(layout, i);
            if (target >= at - 5 && target <= at + 8 && i != at - 1 && i != at + 2) return false;
        }
        return true;
    }

    /** [store] is the one final story store without interfaces extending [method]'s class. */
    private static boolean soleStoryStore(Method method, String store, Map<String, ClassDef> storyStores) {
        List<String> eligibleStores = new ArrayList<>();
        for (ClassDef candidate : storyStores.values()) {
            if (method.getDefiningClass().equals(candidate.getSuperclass()) && AccessFlags.FINAL.isSet(candidate.getAccessFlags())
                    && candidate.getInterfaces().isEmpty()) eligibleStores.add(candidate.getType());
        }
        return eligibleStores.equals(List.of(store));
    }

    private static int retryRegister(Instruction instruction) {
        return instruction instanceof OneRegisterInstruction ? ((OneRegisterInstruction) instruction).getRegisterA() : -1;
    }

    private static String referenceAt(Instruction instruction) {
        return instruction instanceof ReferenceInstruction ? ((ReferenceInstruction) instruction).getReference().toString() : null;
    }

    private static MethodReference calledMethod(Instruction instruction) {
        return instruction instanceof ReferenceInstruction && ((ReferenceInstruction) instruction).getReference() instanceof MethodReference
                ? (MethodReference) ((ReferenceInstruction) instruction).getReference() : null;
    }

    private static boolean nativeRetryCall(MethodReference call, Method method, String result, String parameter) {
        return call != null && call.getDefiningClass().equals(method.getDefiningClass()) && call.getReturnType().equals(result)
                && call.getParameterTypes().equals(List.of(parameter));
    }

    private static int branchIndex(Layout layout, int at) {
        Instruction instruction = layout.instructions.get(at);
        if (!(instruction instanceof OffsetInstruction)) return -1;
        return layout.addresses.indexOf(layout.addresses.get(at) + ((OffsetInstruction) instruction).getCodeOffset());
    }

    /** [m]'s instructions, in order. */
    private static List<Instruction> instructions(Method m) {
        List<Instruction> body = new ArrayList<>();
        if (m.getImplementation() != null) for (Instruction i : m.getImplementation().getInstructions()) body.add(i);
        return body;
    }

    /**
     * A once-call or shared-call rule's "sites returns": the hook goes in once right before each
     * return-object of its method, however many Redex leaves there. Save in the post menu's settle
     * call sits before the one return of 454 arm64's feed menu builder, and before each of 9 to 22
     * where the other ABIs merged that builder into a switch. Other hooks a later patch puts at the
     * same returns may come between, as long as each is a static call into the extension answering
     * nothing: Leave out menu items' feedRows follows settle there. In a void method it's each
     * return-void instead, as SeekShapes.storyBarDrawn sits before each of the story bar onDraw's,
     * and in a method answering a primitive each return or return-wide, as GlassTopBar's padding
     * hooks answer the ()F getters of the inbox's and the chat list's paddings.
     */
    static final int SITES_RETURNS = -1;

    /** A sole-call rule's "sites each": the hook once in place of each call the clean build makes there. */
    static final int SITES_EACH = -2;

    /**
     * Why the calls at [sites] aren't each right before a return of [body] (return-object,
     * return-void, or return and return-wide for a primitive), one per return, or null when they
     * are. A run of the extension's void static calls between one and its return still counts as
     * right before. So does a hook that answers the value returned: its move-result of the return's
     * kind into the returned register, and for an object a check-cast of that register back to the
     * method's return type, may sit between it and the return (Swipe through saved reels'
     * SavedReels.opened in the Reels viewer factory, GlassTopBar.composeTopPadding in the inbox
     * padding's top).
     */
    static String beforeEachReturn(List<Instruction> body, List<Integer> sites) {
        int returns = 0;
        List<Integer> bare = new ArrayList<>();
        for (int k = 0; k < body.size(); k++) {
            Opcode op = body.get(k).getOpcode();
            Opcode result = answerOf(op);
            if (result == null && op != Opcode.RETURN_VOID) continue;
            returns++;
            int before = k - 1;
            if (result != null) {
                int returned = ((OneRegisterInstruction) body.get(k)).getRegisterA();
                int answer = before;
                if (op == Opcode.RETURN_OBJECT && answer >= 0 && body.get(answer).getOpcode() == Opcode.CHECK_CAST
                        && ((OneRegisterInstruction) body.get(answer)).getRegisterA() == returned) answer--;
                if (answer >= 1 && body.get(answer).getOpcode() == result
                        && ((OneRegisterInstruction) body.get(answer)).getRegisterA() == returned
                        && sites.contains(answer - 1)) before = answer - 1;
            }
            while (before >= 0 && !sites.contains(before) && isExtensionVoidCall(body.get(before))) before--;
            if (!sites.contains(before)) bare.add(k);
        }
        if (returns == 0) return "it has no return";
        if (!bare.isEmpty()) return bare.size() + " of its " + returns + " returns without the call right before, at " + bare;
        if (sites.size() != returns) return sites.size() - returns + " more than its " + returns + " returns";
        return null;
    }

    /**
     * The move-result that reads a hook's answer into what return [op] returns: move-result-object for
     * return-object, move-result-wide for return-wide, move-result for a return of an int, float or
     * other narrow value. Null for return-void and anything that isn't a return.
     */
    private static Opcode answerOf(Opcode op) {
        if (op == Opcode.RETURN_OBJECT) return Opcode.MOVE_RESULT_OBJECT;
        if (op == Opcode.RETURN_WIDE) return Opcode.MOVE_RESULT_WIDE;
        if (op == Opcode.RETURN) return Opcode.MOVE_RESULT;
        return null;
    }

    /** Whether [i] is an invoke-static of a HushGram extension method answering nothing. */
    private static boolean isExtensionVoidCall(Instruction i) {
        if (i.getOpcode() != Opcode.INVOKE_STATIC && i.getOpcode() != Opcode.INVOKE_STATIC_RANGE) return false;
        if (!(i instanceof ReferenceInstruction) || !(((ReferenceInstruction) i).getReference() instanceof MethodReference)) return false;
        MethodReference callee = (MethodReference) ((ReferenceInstruction) i).getReference();
        return callee.getDefiningClass().startsWith("Lapp/hushgram/extension/") && callee.getReturnType().equals("V");
    }

    /** The index in [body] of each invoke of [callee]. */
    private static List<Integer> callSites(List<Instruction> body, String callee) {
        List<Integer> sites = new ArrayList<>();
        for (int k = 0; k < body.size(); k++) {
            Instruction i = body.get(k);
            if (i.getOpcode().name.startsWith("invoke") && i instanceof ReferenceInstruction
                    && ((ReferenceInstruction) i).getReference().toString().equals(callee)) sites.add(k);
        }
        return sites;
    }

    /** The registers an invoke passes, in order, as a list. */
    private static List<Integer> callRegisters(Instruction i) {
        List<Integer> registers = new ArrayList<>();
        for (int register : invokeRegisters(i)) registers.add(register);
        return registers;
    }

    /** "v2, v1" for [registers]. */
    private static String registerList(List<Integer> registers) {
        List<String> named = new ArrayList<>();
        for (int register : registers) named.add("v" + register);
        return String.join(", ", named);
    }

    /**
     * The registers of each call to [callee] that [method] makes in [clean], in every dex entry
     * defining it. Only its own class's methods are read.
     */
    private static List<List<Integer>> cleanCallRegisters(File clean, String method, String callee) throws Exception {
        String type = method.substring(0, method.indexOf("->"));
        List<List<Integer>> calls = new ArrayList<>();
        MultiDexContainer<? extends DexFile> container = DexFileFactory.loadDexContainer(clean, Opcodes.getDefault());
        for (String entry : container.getDexEntryNames()) {
            for (ClassDef cd : container.getEntry(entry).getDexFile().getClasses()) {
                if (!cd.getType().equals(type)) continue;
                for (Method m : cd.getMethods()) {
                    if (!sig(cd, m).equals(method)) continue;
                    List<Instruction> body = instructions(m);
                    for (int at : callSites(body, callee)) calls.add(callRegisters(body.get(at)));
                }
            }
        }
        return calls;
    }

    /**
     * FIRST when [m]'s first call to [callee] has only plain instructions before it (no other
     * call, branch, switch, return or throw), LATER when it calls it after one, NOT_CALLED when it
     * doesn't call it at all.
     */
    private static int callOf(Method m, String callee) {
        boolean plainSoFar = true;
        boolean called = false;
        for (Instruction i : m.getImplementation().getInstructions()) {
            String name = i.getOpcode().name;
            if (name.startsWith("invoke") && i instanceof ReferenceInstruction
                    && ((ReferenceInstruction) i).getReference().toString().equals(callee)) {
                if (plainSoFar) return FIRST;
                called = true;
            }
            if (name.startsWith("invoke") || name.startsWith("return") || name.startsWith("goto")
                    || name.startsWith("if-") || name.endsWith("-switch") || name.equals("throw")) {
                plainSoFar = false;
            }
        }
        return called ? LATER : NOT_CALLED;
    }

    /**
     * What a picking rule picks its method by, as a finding says it after "the one method" or, with
     * [many], after "2 methods": holding its strings, then its shape and the call it makes when it
     * names them, or for a class-holding rule its shape and its call, then in a class holding its
     * strings.
     */
    private static String describePicked(Contract rule, boolean many) {
        List<String> quoted = new ArrayList<>();
        for (String s : rule.strings) quoted.add("\"" + s + "\"");
        String strings = quoted.size() == 1 ? quoted.get(0)
                : String.join(", ", quoted.subList(0, quoted.size() - 1)) + " and " + quoted.get(quoted.size() - 1);
        String shape = rule.shape == null ? null
                : "with the shape " + (rule.isStatic == null ? "" : rule.isStatic ? "static " : "instance ") + rule.shape;
        String call = rule.call == null ? null
                : (rule.callStatic == null ? "a call to " : rule.callStatic ? "a static call to " : "an instance call to ") + rule.call;
        String lacks = rule.lack == null ? null
                : isFieldReference(rule.lack)
                        ? (rule.lackStatic == null ? "no use of " : rule.lackStatic ? "no static use of " : "no instance use of ") + rule.lack
                        : (rule.lackStatic == null ? "no call to " : rule.lackStatic ? "no static call to " : "no instance call to ") + rule.lack;
        String how = call == null ? shape : shape == null ? "with " + call : shape + " and " + call;
        if (lacks != null) how = how == null ? "with " + lacks : how + " and " + lacks;
        String holding = rule.pooled ? "holding or asking a string pool for " : "holding ";
        if (rule.byClass) return (how == null ? "" : how + " ") + (many ? "sit in" : "in") + " a class " + holding + strings;
        return (many ? rule.pooled ? "hold or ask a string pool for " : "hold " : holding) + strings + (how == null ? "" : " " + how);
    }

    /** ": " and the first eight of [methods], or nothing for none. */
    private static String named(List<String> methods) {
        if (methods.isEmpty()) return "";
        List<String> shown = methods.subList(0, Math.min(8, methods.size()));
        return ": " + String.join(", ", shown) + (methods.size() > shown.size() ? " and " + (methods.size() - shown.size()) + " more" : "");
    }

    /** The first register an invoke names, or -1 for an instruction that isn't one. */
    private static int firstRegister(Instruction i) {
        if (i instanceof RegisterRangeInstruction) return ((RegisterRangeInstruction) i).getStartRegister();
        if (i instanceof FiveRegisterInstruction && ((FiveRegisterInstruction) i).getRegisterCount() > 0) {
            return ((FiveRegisterInstruction) i).getRegisterC();
        }
        return -1;
    }

    /**
     * Adds [cd] to the classes of each type name its {@code getTypeName()} loads as a literal, for
     * the type names a contract asks about.
     */
    private static void recordTypeNamed(ClassDef cd, Method m, Map<String, Set<String>> typeNamedClasses) {
        if (!m.getName().equals("getTypeName") || !m.getReturnType().equals("Ljava/lang/String;")
                || !m.getParameterTypes().isEmpty() || m.getImplementation() == null) {
            return;
        }
        for (Instruction i : m.getImplementation().getInstructions()) {
            if (!(i instanceof ReferenceInstruction)) continue;
            Reference r = ((ReferenceInstruction) i).getReference();
            if (!(r instanceof StringReference)) continue;
            Set<String> classes = typeNamedClasses.get(((StringReference) r).getString());
            if (classes != null) classes.add(cd.getType());
        }
    }

    /**
     * The first call [m] makes, before any return or throw in its instruction order, to a method of
     * [owner], or of any class when [owner] is null, that takes no arguments, or an empty string
     * when there is none. A filled stub makes that call first thing; the stub's own body, left after
     * it, only answers a marker.
     */
    private static String firstCallBeforeReturn(Method m, String owner) {
        if (m.getImplementation() == null) return "";
        for (Instruction i : m.getImplementation().getInstructions()) {
            String name = i.getOpcode().name;
            if (name.startsWith("return") || name.equals("throw")) return "";
            if (!(i instanceof ReferenceInstruction) || !name.startsWith("invoke")) continue;
            Reference r = ((ReferenceInstruction) i).getReference();
            if (r instanceof MethodReference
                    && (owner == null || ((MethodReference) r).getDefiningClass().equals(owner))
                    && ((MethodReference) r).getParameterTypes().isEmpty()) {
                return r.toString();
            }
        }
        return "";
    }

    /**
     * The first call [m] makes, before any return or throw in its instruction order, to a method of
     * a class whose type doesn't start with [prefix], whatever it takes, or an empty string when
     * there is none. A call into the extension on the way there doesn't count, and doesn't stop the
     * search.
     */
    private static String firstCallOutside(Method m, String prefix) {
        if (m.getImplementation() == null) return "";
        for (Instruction i : m.getImplementation().getInstructions()) {
            String name = i.getOpcode().name;
            if (name.startsWith("return") || name.equals("throw")) return "";
            if (!(i instanceof ReferenceInstruction) || !name.startsWith("invoke")) continue;
            Reference r = ((ReferenceInstruction) i).getReference();
            if (r instanceof MethodReference && !((MethodReference) r).getDefiningClass().startsWith(prefix)) {
                return r.toString();
            }
        }
        return "";
    }

    private static Set<String> dexEntries(File apk) throws Exception {
        MultiDexContainer<? extends DexFile> container =
                DexFileFactory.loadDexContainer(apk, Opcodes.getDefault());
        return new TreeSet<>(container.getDexEntryNames());
    }

    /**
     * Signature -> the print of each of its definitions ("registerCount:bodyHash"), sorted and
     * joined with a space, for every method of an APK.
     *
     * <p>A signature can be defined in more than one dex entry. Instagram 449's split bundle, merged,
     * carries the in-app browser's standalone dex twice (lib/arm64-v8a/libhelium_standalone.dex.so
     * and assets/heliumcore/helium_standalone.dex.force-store) beside assets/heliumcore/classes.dex,
     * and 12,525 of its signatures have more than one definition. On Facebook 580, where the same
     * browser ships, 480 of its methods were in classes*.dex too, 212 of them with other bodies.
     * dexlib2 reads the entries in name order, and keyed one body to a signature, the last copy
     * stood for every one: the browser's copy in lib/ hid whatever a patch did to the classes*.dex
     * one, and read against base.apk, which has no such copy, those 212 came out changed. So every
     * definition counts, and a signature is changed when the multiset of its definitions' prints is.
     */
    private static Map<String, String> fingerprintAll(File apk) throws Exception {
        Map<String, String> out = new HashMap<>(1 << 20);
        MultiDexContainer<? extends DexFile> container =
                DexFileFactory.loadDexContainer(apk, Opcodes.getDefault());
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (String entry : container.getDexEntryNames()) {
            for (ClassDef cd : container.getEntry(entry).getDexFile().getClasses()) {
                for (Method m : cd.getMethods()) out.merge(sig(cd, m), print(m, digest), DexDiff::joinPrints);
            }
        }
        return out;
    }

    /**
     * What keeps [merged] from carrying every classes*.dex at [base]'s root byte for byte, and no
     * other classes*.dex there: "lacks", "changes" and "adds" with the entry names, or nothing.
     *
     * <p>The comparison reads a bundle's merge, which carries no signature, while Meta's signer is
     * checked on base.apk and the device half runs base.apk. The CLI's merger copies base.apk's
     * classes*.dex as they are; other dex a merge carries (Instagram 449's in-app browser's, from
     * split_heliumcore.apk, three entries) came from the splits under other names.
     */
    private static List<String> rootDexMismatch(File base, File merged) throws Exception {
        Map<String, String> baseDex = rootDexDigests(base);
        Map<String, String> mergedDex = rootDexDigests(merged);
        if (baseDex.isEmpty()) return List.of("was handed a " + base.getName() + " with no classes*.dex to hold it to");
        List<String> lacks = new ArrayList<>(), changes = new ArrayList<>(), adds = new ArrayList<>();
        for (Map.Entry<String, String> e : baseDex.entrySet()) {
            String other = mergedDex.get(e.getKey());
            if (other == null) lacks.add(e.getKey());
            else if (!other.equals(e.getValue())) changes.add(e.getKey());
        }
        for (String name : mergedDex.keySet()) if (!baseDex.containsKey(name)) adds.add(name);
        List<String> said = new ArrayList<>();
        if (!lacks.isEmpty()) said.add("lacks " + String.join(", ", lacks));
        if (!changes.isEmpty()) said.add("changes " + String.join(", ", changes));
        if (!adds.isEmpty()) said.add("adds " + String.join(", ", adds));
        return said;
    }

    /** classes*.dex entry name at an APK's root -> the SHA-256 of its bytes. */
    private static Map<String, String> rootDexDigests(File apk) throws Exception {
        Map<String, String> out = new TreeMap<>();
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(apk)) {
            for (java.util.zip.ZipEntry entry : java.util.Collections.list(zip.entries())) {
                if (!entry.getName().matches("classes\\d*\\.dex")) continue;
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                try (java.io.InputStream in = zip.getInputStream(entry)) {
                    byte[] buffer = new byte[1 << 16];
                    for (int n; (n = in.read(buffer)) > 0; ) digest.update(buffer, 0, n);
                }
                out.put(entry.getName(), java.util.HexFormat.of().formatHex(digest.digest()));
            }
        }
        return out;
    }

    /** One definition's "registerCount:bodyHash": its register count and its rendered body's hash. */
    private static String print(Method m, MessageDigest digest) throws Exception {
        MethodImplementation impl = m.getImplementation();
        StringBuilder body = new StringBuilder();
        int registers = 0;
        if (impl != null) {
            registers = impl.getRegisterCount();
            for (Instruction i : impl.getInstructions()) body.append(render(i)).append('\n');
            for (String t : tryBlocks(impl)) body.append(t).append('\n');
        }
        digest.reset();
        byte[] hash = digest.digest(body.toString().getBytes("UTF-8"));
        StringBuilder hex = new StringBuilder();
        for (int k = 0; k < 8; k++) hex.append(String.format("%02x", hash[k]));
        return registers + ":" + hex;
    }

    /** Two joined print lists as one, sorted, so the same definitions compare equal in any order. */
    private static String joinPrints(String a, String b) {
        List<String> all = new ArrayList<>(prints(a));
        all.addAll(prints(b));
        java.util.Collections.sort(all);
        return String.join(" ", all);
    }

    /** The prints fingerprintAll joined for one signature, one per definition; none for null. */
    private static List<String> prints(String joined) {
        return joined == null ? List.of() : Arrays.asList(joined.split(" "));
    }

    /** How many of fingerprintAll's signatures have more than one definition. */
    private static int multiplyDefined(Map<String, String> prints) {
        int count = 0;
        for (String joined : prints.values()) if (joined.indexOf(' ') >= 0) count++;
        return count;
    }

    /** The items of [a] that [b] doesn't hold, counting duplicates. */
    private static <T> List<T> without(List<T> a, List<T> b) {
        List<T> left = new ArrayList<>(b);
        List<T> out = new ArrayList<>();
        for (T item : a) if (!left.remove(item)) out.add(item);
        return out;
    }

    /** Signature -> the rendered body of each of its definitions, in dex entry order, for the named methods only. */
    private static Map<String, List<List<String>>> bodiesOf(File apk, Set<String> wanted) throws Exception {
        Map<String, List<List<String>>> out = new LinkedHashMap<>();
        MultiDexContainer<? extends DexFile> container =
                DexFileFactory.loadDexContainer(apk, Opcodes.getDefault());
        for (String entry : container.getDexEntryNames()) {
            for (ClassDef cd : container.getEntry(entry).getDexFile().getClasses()) {
                for (Method m : cd.getMethods()) {
                    String s = sig(cd, m);
                    if (!wanted.contains(s)) continue;
                    List<String> body = new ArrayList<>();
                    MethodImplementation impl = m.getImplementation();
                    if (impl != null) {
                        body.add("# registers=" + impl.getRegisterCount());
                        for (Instruction i : impl.getInstructions()) body.add(render(i));
                        body.addAll(tryBlocks(impl));
                    }
                    out.computeIfAbsent(s, k -> new ArrayList<>()).add(body);
                }
            }
        }
        return out;
    }

    /** Each try block as a line, so an exception range that moved is a body that changed. */
    private static List<String> tryBlocks(MethodImplementation impl) {
        List<String> out = new ArrayList<>();
        for (TryBlock<? extends ExceptionHandler> block : impl.getTryBlocks()) {
            StringBuilder b = new StringBuilder("# try start=").append(block.getStartCodeAddress())
                    .append(" units=").append(block.getCodeUnitCount());
            for (ExceptionHandler handler : block.getExceptionHandlers()) {
                b.append(" catch(").append(handler.getExceptionType())
                        .append(")->").append(handler.getHandlerCodeAddress());
            }
            out.add(b.toString());
        }
        return out;
    }

    private static String sig(ClassDef cd, Method m) {
        StringBuilder b = new StringBuilder(cd.getType()).append("->").append(m.getName()).append('(');
        for (CharSequence p : m.getParameterTypes()) b.append(p);
        return b.append(')').append(m.getReturnType()).toString();
    }

    /** One instruction as text: opcode, registers, branch offset, literal, reference, max register. */
    private static String render(Instruction i) {
        StringBuilder b = new StringBuilder(i.getOpcode().name);
        List<String> regs = new ArrayList<>();
        int maxReg = -1;
        if (i instanceof RegisterRangeInstruction) {
            RegisterRangeInstruction r = (RegisterRangeInstruction) i;
            regs.add("v" + r.getStartRegister() + "..v" + (r.getStartRegister() + r.getRegisterCount() - 1));
            maxReg = r.getStartRegister() + r.getRegisterCount() - 1;
        } else if (i instanceof FiveRegisterInstruction) {
            FiveRegisterInstruction r = (FiveRegisterInstruction) i;
            int n = r.getRegisterCount();
            int[] all = { r.getRegisterC(), r.getRegisterD(), r.getRegisterE(), r.getRegisterF(), r.getRegisterG() };
            for (int k = 0; k < n; k++) { regs.add("v" + all[k]); maxReg = Math.max(maxReg, all[k]); }
        } else if (i instanceof ThreeRegisterInstruction) {
            ThreeRegisterInstruction r = (ThreeRegisterInstruction) i;
            regs.add("v" + r.getRegisterA());
            regs.add("v" + r.getRegisterB());
            regs.add("v" + r.getRegisterC());
            maxReg = Math.max(r.getRegisterA(), Math.max(r.getRegisterB(), r.getRegisterC()));
        } else if (i instanceof TwoRegisterInstruction) {
            TwoRegisterInstruction r = (TwoRegisterInstruction) i;
            regs.add("v" + r.getRegisterA());
            regs.add("v" + r.getRegisterB());
            maxReg = Math.max(r.getRegisterA(), r.getRegisterB());
        } else if (i instanceof OneRegisterInstruction) {
            regs.add("v" + ((OneRegisterInstruction) i).getRegisterA());
            maxReg = ((OneRegisterInstruction) i).getRegisterA();
        }
        // A wide destination names its low half and occupies the pair, so it reaches one higher
        // than it says. Only the destination: dexlib2 does not describe which sources are wide,
        // and guessing there would fail a valid narrow destination sitting above a wide source.
        if (i.getOpcode().setsWideRegister() && i instanceof OneRegisterInstruction) {
            maxReg = Math.max(maxReg, ((OneRegisterInstruction) i).getRegisterA() + 1);
        }
        if (!regs.isEmpty()) b.append(' ').append(String.join(", ", regs));
        if (i instanceof OffsetInstruction) {
            b.append(", ").append(String.format("%+d", ((OffsetInstruction) i).getCodeOffset()));
        }
        if (i instanceof WideLiteralInstruction) {
            b.append(", #").append(((WideLiteralInstruction) i).getWideLiteral());
        }
        if (i instanceof ReferenceInstruction) {
            Reference r = ((ReferenceInstruction) i).getReference();
            if (r != null) b.append(", ").append(r);
        }
        // A payload's cases and values are part of the body: a case moved to another target
        // changed nothing else, and left out of the text, the method read as untouched.
        if (i instanceof SwitchPayload) {
            for (SwitchElement e : ((SwitchPayload) i).getSwitchElements()) {
                b.append(' ').append(e.getKey()).append("->").append(String.format("%+d", e.getOffset()));
            }
        }
        if (i instanceof ArrayPayload) {
            b.append(" width=").append(((ArrayPayload) i).getElementWidth());
            for (Number n : ((ArrayPayload) i).getArrayElements()) b.append(' ').append(n);
        }
        return b.append(" |maxreg=").append(maxReg).toString();
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 4 || args.length > 6) {
            System.err.println("usage: DexDiff <cleanApk> <patchedApk> <reportFile> <removalAllowlist> [<contracts> [<signedBase>]]");
            System.exit(2);
        }
        File clean = new File(args[0]);
        File patched = new File(args[1]);
        File allowlistFile = new File(args[3]);
        RemovalAllowlist allowlist = readRemovalAllowlist(allowlistFile);
        File contractFile = args.length > 4 ? new File(args[4]) : null;
        List<Contract> contracts = readContracts(contractFile, clean);
        // The base.apk whose signer was checked, when the clean side is the bundle's merge.
        File signedBase = args.length > 5 ? new File(args[5]) : null;
        List<String> baseMismatch = signedBase == null ? List.of() : rootDexMismatch(signedBase, clean);

        System.out.println("[diff] fingerprinting clean " + clean.getName());
        Map<String, String> before = fingerprintAll(clean);
        Set<String> beforeDexEntries = dexEntries(clean);
        System.out.println("[diff] " + before.size() + " methods");
        System.out.println("[diff] fingerprinting patched " + patched.getName());
        Map<String, String> after = fingerprintAll(patched);
        Set<String> afterDexEntries = dexEntries(patched);
        System.out.println("[diff] " + after.size() + " methods");
        System.out.println("[diff] signatures defined in more than one dex entry: clean " + multiplyDefined(before)
                + ", patched " + multiplyDefined(after));

        Set<String> changed = new TreeSet<>();
        Set<String> added = new TreeSet<>();
        for (Map.Entry<String, String> e : after.entrySet()) {
            String was = before.get(e.getKey());
            if (was == null) added.add(e.getKey());
            else if (!was.equals(e.getValue())) changed.add(e.getKey());
        }
        // A method gone from the patched APK, or one of its definitions gone while a copy in another
        // dex entry stays: a definition the clean build has more of than the patched one.
        Set<String> removed = new TreeSet<>();
        for (Map.Entry<String, String> e : before.entrySet()) {
            if (prints(after.get(e.getKey())).size() < prints(e.getValue()).size()) removed.add(e.getKey());
        }
        // The clean side is Meta's build, which carries none of the bundle's code. A merged bundle
        // carries no signature to prove that the way base.apk does, and a patched build on the clean
        // side would hide everything the bundle added.
        Set<String> cleanOwn = new TreeSet<>();
        for (String s : before.keySet()) if (s.startsWith(OWN)) cleanOwn.add(s);
        Set<String> removedDexEntries = new TreeSet<>(beforeDexEntries);
        removedDexEntries.removeAll(afterDexEntries);

        Set<String> rejectedRemoved = new TreeSet<>(removed);
        rejectedRemoved.removeAll(allowlist.methods);
        Set<String> rejectedDexEntries = new TreeSet<>(removedDexEntries);
        rejectedDexEntries.removeAll(allowlist.dexEntries);
        Set<String> staleAllowedMethods = new TreeSet<>(allowlist.methods);
        staleAllowedMethods.removeAll(removed);
        Set<String> staleAllowedDexEntries = new TreeSet<>(allowlist.dexEntries);
        staleAllowedDexEntries.removeAll(removedDexEntries);

        Set<String> ownAdded = new TreeSet<>();
        for (String s : added) if (s.startsWith(OWN)) ownAdded.add(s);

        System.out.println("[diff] host methods changed: " + changed.size());
        System.out.println("[diff] methods added: " + added.size()
                + " (" + ownAdded.size() + " under " + OWN + ")");
        System.out.println("[diff] methods removed: " + removed.size()
                + " (rejected " + rejectedRemoved.size() + ")");
        System.out.println("[diff] DEX entries removed: " + removedDexEntries.size()
                + " (rejected " + rejectedDexEntries.size() + ")");

        // A pair of files with nothing between them is not a clean bill of health, it is the wrong
        // pair of files. Both of these were reachable by pointing the run at one APK twice.
        int problems = 0;
        if (!baseMismatch.isEmpty()) {
            System.out.println("[diff] FAIL: the clean APK " + clean.getName() + " doesn't carry " + signedBase.getName()
                    + "'s code as it is: it " + String.join("; ", baseMismatch) + ". Meta's signer was checked on "
                    + signedBase.getName() + ", so this would compare against code nobody checked.");
            problems++;
        } else if (signedBase != null) {
            System.out.println("[diff] the clean APK carries " + signedBase.getName() + "'s classes*.dex byte for byte");
        }
        if (!cleanOwn.isEmpty()) {
            System.out.println("[diff] FAIL: the clean APK carries " + cleanOwn.size() + " method"
                    + (cleanOwn.size() == 1 ? "" : "s") + " under " + OWN + " (" + cleanOwn.iterator().next()
                    + (cleanOwn.size() == 1 ? "" : " first") + "), so it is a patched build, not the one the patch started from.");
            problems++;
        }
        if (changed.isEmpty()) {
            System.out.println("[diff] FAIL: no host method differs, so these two APKs are not a "
                    + "clean build and a patched build of it.");
            problems++;
        }
        if (ownAdded.isEmpty()) {
            System.out.println("[diff] FAIL: the patched APK carries no method under " + OWN
                    + ", so no extension code was added to it.");
            problems++;
        }
        if (!rejectedRemoved.isEmpty()) {
            System.out.println("[diff] FAIL: removed host methods are not allowed:");
            for (String method : rejectedRemoved) System.out.println("[diff]   " + method);
            problems += rejectedRemoved.size();
        }
        if (!rejectedDexEntries.isEmpty()) {
            System.out.println("[diff] FAIL: removed DEX entries are not allowed:");
            for (String entry : rejectedDexEntries) System.out.println("[diff]   " + entry);
            problems += rejectedDexEntries.size();
        }
        if (!staleAllowedMethods.isEmpty() || !staleAllowedDexEntries.isEmpty()) {
            System.out.println("[diff] FAIL: the removal allowlist contains entries this pair did not remove:");
            for (String method : staleAllowedMethods) System.out.println("[diff]   method " + method);
            for (String entry : staleAllowedDexEntries) System.out.println("[diff]   dex " + entry);
            problems += staleAllowedMethods.size() + staleAllowedDexEntries.size();
        }

        System.out.println("[diff] reading both bodies for the changed and added methods");
        Set<String> wanted = new TreeSet<>(changed);
        wanted.addAll(added);
        Map<String, List<List<String>>> beforeBodies = bodiesOf(clean, changed);
        Map<String, List<List<String>>> afterBodies = bodiesOf(patched, wanted);

        // Every method the patch wrote or touched, the host's and the bundle's alike: each
        // definition of it the clean build doesn't have.
        System.out.println("[diff] checking branches, invokes, parameters and try ranges of "
                + (changed.size() + added.size()) + " methods");
        Set<String> structuralWanted = new TreeSet<>(changed);
        structuralWanted.addAll(added);
        Map<String, List<String>> fresh = new HashMap<>();
        for (String s : structuralWanted) fresh.put(s, without(prints(after.get(s)), prints(before.get(s))));
        Map<String, List<String>> structural = structuralPass(patched, clean, structuralWanted, fresh, contracts);
        int structuralCount = 0;
        for (Map.Entry<String, List<String>> e : structural.entrySet()) {
            for (String finding : e.getValue()) {
                structuralCount++;
                System.out.println("[diff] FAIL: " + finding
                        + (e.getKey().equals("contract") ? "" : "  in " + e.getKey()));
            }
        }
        System.out.println("[diff] structural findings: " + structuralCount);
        problems += structuralCount;

        PrintWriter report = new PrintWriter(args[2], "UTF-8");
        try {
            report.println("Methods a patched APK does not share with the clean build it came from.");
            report.println("clean:   " + clean.getAbsolutePath());
            report.println("patched: " + patched.getAbsolutePath());
            report.println("removal allowlist: " + allowlistFile.getAbsolutePath());
            report.println("contracts: " + (contractFile == null ? "none" : contractFile.getAbsolutePath()));
            if (contractFile != null) {
                List<File> features = contractFiles(contractFile);
                if (features.size() > 1) {
                    List<String> paths = new ArrayList<>();
                    for (File feature : features.subList(1, features.size())) paths.add(featurePath(contractFile, feature));
                    report.println("feature contracts: " + String.join(", ", paths));
                }
            }
            report.println("changed=" + changed.size() + " added=" + added.size()
                    + " (own=" + ownAdded.size() + ") removed=" + removed.size()
                    + " removedDex=" + removedDexEntries.size());
            report.println();

            report.println("Structural findings: " + structuralCount);
            for (Map.Entry<String, List<String>> e : structural.entrySet()) {
                report.println("  " + e.getKey());
                for (String finding : e.getValue()) report.println("    FAIL  " + finding);
            }
            report.println();

            report.println("Removed methods:");
            for (String method : removed) {
                report.println((allowlist.methods.contains(method) ? "  allowed " : "  FAIL    ") + method);
            }
            report.println("Removed DEX entries:");
            for (String entry : removedDexEntries) {
                report.println((allowlist.dexEntries.contains(entry) ? "  allowed " : "  FAIL    ") + entry);
            }
            report.println("Stale removal allowlist entries:");
            for (String method : staleAllowedMethods) report.println("  FAIL    method " + method);
            for (String entry : staleAllowedDexEntries) report.println("  FAIL    dex " + entry);
            report.println();

            int overRegister = 0;
            int unreadable = 0;

            for (String s : changed) {
                // The definitions both builds have, body for body, are copies in other dex entries
                // the patch left alone. What's left on each side is paired in dex entry order.
                List<List<String>> cleanBodies = beforeBodies.getOrDefault(s, List.of());
                List<List<String>> patchedBodies = afterBodies.getOrDefault(s, List.of());
                List<List<String>> befores = without(cleanBodies, patchedBodies);
                List<List<String>> afters = without(patchedBodies, cleanBodies);
                int pairs = Math.max(befores.size(), afters.size());
                for (int k = 0; k < pairs; k++) {
                    List<String> b = k < befores.size() ? befores.get(k) : List.of();
                    List<String> a = k < afters.size() ? afters.get(k) : List.of();
                    int regsBefore = registersOf(b), regsAfter = registersOf(a);
                    report.println("==== " + s + (pairs == 1 ? "" : "  (definition " + (k + 1) + " of " + pairs + " that differ)"));
                    report.println("     registers " + regsBefore + " -> " + regsAfter
                            + ", instructions " + Math.max(0, b.size() - 1) + " -> " + Math.max(0, a.size() - 1));
                    if (regsAfter < 0 && !a.isEmpty()) {
                        // Nothing to hold the injected lines to. Silently skipping this was a hole:
                        // any method the second pass failed to render passed the check by default.
                        report.println("  !  no register count could be read for this method");
                        unreadable++;
                    }
                    List<String> onlyAfter = minus(a, b);
                    for (String line : minus(b, a)) report.println("  -  " + line);
                    for (String line : onlyAfter) {
                        int high = highestRegister(line);
                        boolean bad = high >= 0 && regsAfter >= 0 && high >= regsAfter;
                        if (bad) overRegister++;
                        report.println("  +  " + line + (bad ? "   <<< REGISTER >= registerCount" : ""));
                    }
                    report.println();
                }
            }

            // Added methods are where registers are chosen by hand rather than reused from the
            // host, which is exactly where an out-of-range one would come from: the extension's,
            // and the helpers a patch adds to one of the app's own classes (Hushfacebook's story,
            // reel and video downloads each add one). Only the extension's were read here until 2026-09-26.
            // Each definition of one is read, in whichever dex entry it landed.
            for (String s : added) {
                for (List<String> a : afterBodies.getOrDefault(s, List.of())) {
                    int regsAfter = registersOf(a);
                    if (a.isEmpty()) continue;
                    List<String> offending = new ArrayList<>();
                    for (String line : a) {
                        if (line.startsWith("#")) continue;
                        int high = highestRegister(line);
                        if (high >= 0 && regsAfter >= 0 && high >= regsAfter) offending.add(line);
                    }
                    if (regsAfter < 0) {
                        report.println("==== added " + s);
                        report.println("  !  no register count could be read for this method");
                        unreadable++;
                    }
                    if (offending.isEmpty()) continue;
                    overRegister += offending.size();
                    report.println("==== added " + s);
                    report.println("     registers " + regsAfter);
                    for (String line : offending) {
                        report.println("  +  " + line + "   <<< REGISTER >= registerCount");
                    }
                    report.println();
                }
            }

            report.println("Lines naming a register at or above the method's register count: " + overRegister);
            report.println("Methods whose register count could not be read: " + unreadable);
            System.out.println("[diff] methods whose register count could not be read: " + unreadable);
            System.out.println("[diff] injected lines naming an out-of-range register: " + overRegister);
            if (unreadable != 0) problems++;
            if (overRegister != 0) problems++;
        } finally {
            report.close();
        }
        System.out.println("[diff] report written to " + args[2]);
        System.exit(problems == 0 ? 0 : 1);
    }

    /**
     * The register count the body declares, or -1 when the body was not read at all.
     *
     * <p>Zero is a real answer: a static method with no arguments and no locals declares no
     * registers, and R8's synthetic lambda bridges are full of them. Treating zero as "unknown"
     * flagged twenty-one of the bundle's own methods as unreadable when nothing was wrong.
     */
    private static int registersOf(List<String> body) {
        if (body.isEmpty() || !body.get(0).startsWith("# registers=")) return -1;
        return Integer.parseInt(body.get(0).substring("# registers=".length()));
    }

    /** Lines of a that are not in b, counting duplicates. */
    private static List<String> minus(List<String> a, List<String> b) {
        Map<String, Integer> pool = new HashMap<>();
        for (String s : b) pool.merge(s, 1, Integer::sum);
        List<String> out = new ArrayList<>();
        for (String s : a) {
            Integer left = pool.get(s);
            if (left != null && left > 0) pool.put(s, left - 1);
            else if (!s.startsWith("# registers=")) out.add(s);
        }
        return out;
    }

    /** The highest register the instruction touched, read back from the marker render() wrote. */
    private static int highestRegister(String line) {
        int at = line.lastIndexOf("|maxreg=");
        if (at < 0) return -1;
        return Integer.parseInt(line.substring(at + "|maxreg=".length()).trim());
    }
}
