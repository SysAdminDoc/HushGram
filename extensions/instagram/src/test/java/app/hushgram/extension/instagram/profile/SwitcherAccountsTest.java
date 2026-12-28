/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 */
package app.hushgram.extension.instagram.profile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import android.app.Activity;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;

import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;

/** Hide accounts from the switcher (#1277): the listed accounts leave the switcher's list and map until shown. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class SwitcherAccountsTest {
    @Rule public final SettingsContextRule settingsContext = new SettingsContextRule();

    @After
    public void restore() {
        Settings.HIDE_SWITCHER_ACCOUNTS.resetToDefault();
        Settings.SWITCHER_HIDDEN_ACCOUNTS.resetToDefault();
        SwitcherAccounts.resetForTests();
    }

    /** Prints itself the way Instagram's UserAccountInfo data class does. */
    private static final class Info {
        private final String type;
        private final String name;

        Info(String type, String name) {
            this.type = type;
            this.name = name;
        }

        @Override
        public String toString() {
            return "UserAccountInfo(userId=17841400000" + name.length() + ", obfuscatedId=null, appSource=INSTAGRAM, userType="
                    + type + ", username=" + name + ", name=Some Name, profilePicImageSource=null)";
        }
    }

    /**
     * With the switch on, an account on the list leaves both the switcher's list and its map, whatever
     * the case or a leading @, while the account you're on and the others stay. Off, nothing changes.
     * Show hidden accounts, with no screen lock or PIN to ask here, lets them back in for five minutes.
     */
    @Test
    public void listedAccountsLeaveTheSwitcherUntilShown() {
        Info me = new Info("CURRENT", "me.too");
        Info ann = new Info("OTHER", "Ann_B");
        Info bo = new Info("LOGGED_OUT_SHARED", "bo");
        Settings.SWITCHER_HIDDEN_ACCOUNTS.save("@ann_b\nme.too");

        ArrayList<Object> list = new ArrayList<>(Arrays.asList(me, ann, bo));
        assertSame(list, SwitcherAccounts.switcherList(list));
        assertEquals("off, nothing goes", Arrays.asList(me, ann, bo), list);

        Settings.HIDE_SWITCHER_ACCOUNTS.save(true);
        SwitcherAccounts.switcherList(list);
        assertEquals("the listed account goes, the one you're on stays", Arrays.asList(me, bo), list);
        LinkedHashMap<String, Object> map = new LinkedHashMap<>();
        map.put("1", me);
        map.put("2", ann);
        map.put("3", bo);
        assertSame(map, SwitcherAccounts.switcherMap(map));
        assertEquals("the same for the map", Arrays.asList(me, bo), new ArrayList<>(map.values()));
        ArrayList<Object> strangers = new ArrayList<>(Arrays.asList("ann_b", null));
        SwitcherAccounts.switcherList(strangers);
        assertEquals("what isn't a switcher entry stays", 2, strangers.size());

        long[] now = {1_000L};
        SwitcherAccounts.clock = () -> now[0];
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        SwitcherAccounts.reveal(activity);
        ArrayList<Object> shown = new ArrayList<>(Arrays.asList(me, ann, bo));
        SwitcherAccounts.switcherList(shown);
        assertEquals("shown for a while", Arrays.asList(me, ann, bo), shown);
        now[0] += SwitcherAccounts.REVEAL_MS;
        SwitcherAccounts.switcherList(shown);
        assertEquals("and hidden again after five minutes", Arrays.asList(me, bo), shown);
    }
}
