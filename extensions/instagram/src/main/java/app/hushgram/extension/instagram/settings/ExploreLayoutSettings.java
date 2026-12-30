/*
 * Copyright 2026 Hushfacebook contributors
 * https://github.com/SysAdminDoc/Hushfacebook
 *
 * Modified for HushGram (Instagram), 2026.
 */
package app.hushgram.extension.instagram.settings;

import static java.lang.Boolean.FALSE;
import static java.lang.Boolean.TRUE;
import static app.hushgram.extension.shared.settings.Setting.parent;
import static app.hushgram.extension.shared.settings.Setting.parentsAny;

import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.EnumSetting;
import app.hushgram.extension.shared.settings.IntegerSetting;
import app.hushgram.extension.shared.settings.Setting;
import app.hushgram.extension.shared.settings.StringSetting;

import java.util.Collections;
import java.util.List;

/**
 * Meta AI, Explore and search, notes and the inbox, the share sheet, the phone layout, full screen and the
 * liquid glass tab bar: part of {@link Settings}, which extends this through the other parts, so every
 * field here is still {@code Settings.X} to its callers. The parts keep the order the fields had in
 * Settings, so a full initialization constructs them in that order.
 */
@SuppressWarnings("unused")
public class ExploreLayoutSettings extends PrivacyMessagesTraySettings {
    /**
     * Meta AI in the search bars: the Search tab's ("Search with Meta AI") and the one at the top of
     * your messages ("Search or ask Meta AI"), and the "Ask a follow-up…" bar under search results.
     */
    public static final BooleanSetting HIDE_META_AI_SEARCH =
            new BooleanSetting("hushgram_hide_meta_ai_search", TRUE, true);

    /** Meta AI's units in the home feed: Vibes videos, Meta AI chats and Imagine pictures. */
    public static final BooleanSetting HIDE_META_AI_POSTS =
            new BooleanSetting("hushgram_hide_meta_ai_posts", TRUE);

    /**
     * About this reel at the top of a reel's More menu, in Reels and in the feed: the generated
     * summary, its Sources and the Ask Meta AI box. The menu's other options stay. Off to start.
     */
    public static final BooleanSetting HIDE_ABOUT_THIS_REEL =
            new BooleanSetting("hushgram_hide_about_this_reel", FALSE);

    /** Only the Ask Meta AI box under About this reel's summary. Off to start. */
    public static final BooleanSetting HIDE_ASK_META_AI =
            new BooleanSetting("hushgram_hide_ask_meta_ai", FALSE);

    /**
     * Meta AI's target ("hatch", shown as Muse on some accounts) in the row at the bottom of the
     * share sheet, and its cell in the sheet's grid of people (#879). Both are built each time the
     * sheet opens, and the grid's cell again on each search. Off to start.
     */
    public static final BooleanSetting HIDE_META_AI_SHARE_TARGET =
            new BooleanSetting("hushgram_hide_meta_ai_share_target", FALSE);

    /**
     * The Meet Muse card (Try Muse button) among a profile's banners, built from the profile's data
     * each time the profile or Edit featured opens, and the same card as a quick promotion at the
     * top of Home's feed or your profile. Off to start, like every part added to Hide
     * Meta AI after its first two, so an update never takes the card away unasked.
     */
    public static final BooleanSetting HIDE_META_AI_PROFILE_BANNER =
            new BooleanSetting("hushgram_hide_meta_ai_profile_banner", FALSE);

    /**
     * The Muse button (the blue m) in your own profile's top bar, left out each time the bar is
     * built. Your username, the menu and the bar's other buttons stay. Off to start, like every part
     * added to Hide Meta AI after its first two.
     */
    public static final BooleanSetting HIDE_META_AI_PROFILE_BUTTON =
            new BooleanSetting("hushgram_hide_meta_ai_profile_button", FALSE);

    /**
     * The Blend invite button on a reel, in the Reels viewer and the clips viewer. Everything else
     * on the reel stays. Off to start, since Blend isn't Meta AI and the other switches here don't
     * ask for it.
     */
    public static final BooleanSetting HIDE_META_AI_BLEND =
            new BooleanSetting("hushgram_hide_meta_ai_blend", FALSE);

    /**
     * Meta AI's tool credit at the top of a story (Restyled with Meta AI and its Try it link, and the
     * like), one of the lines the story's header cycles through, and the restyle credit in a reel's
     * byline and pill row. Music, effects, the AI info label and its other lines stay. Off to start,
     * like every part added to Hide Meta AI after its first two. The key keeps its first name, so a
     * saved choice carries over.
     */
    public static final BooleanSetting HIDE_META_AI_STORY_CREDIT =
            new BooleanSetting("hushgram_hide_meta_ai_story_credit", FALSE);

    /** The grid of posts and reels under the Search tab's bar. Search and its results stay. Off to start. */
    public static final BooleanSetting HIDE_EXPLORE_GRID =
            new BooleanSetting("hushgram_hide_explore_grid", FALSE);

    /**
     * The tall reels, one tile wide and two rows high, that {@link app.hushgram.extension.instagram.explore.ExploreGrid}
     * leaves out of Explore's grid with the posts in their block (#880). Pages read after the
     * switch changes follow it. Off to start.
     */
    public static final BooleanSetting HIDE_EXPLORE_TALL_REELS =
            new BooleanSetting("hushgram_hide_explore_tall_reels", FALSE);

    /**
     * The wide videos, the whole grid's width or two tiles wide and a row tall, that
     * {@link app.hushgram.extension.instagram.explore.ExploreGrid} leaves out of Explore's grid
     * (#985), and the single landscape videos (not reels) among a grid section's square tiles.
     * Pages read after the switch changes follow it. Off to start.
     */
    public static final BooleanSetting HIDE_EXPLORE_WIDE_VIDEOS =
            new BooleanSetting("hushgram_hide_explore_wide_videos", FALSE);

    /**
     * The Suggested for you accounts {@link app.hushgram.extension.instagram.explore.SearchSuggestions}
     * leaves out of what shows when you tap the search bar. Recent searches stay. Off to start.
     */
    public static final BooleanSetting HIDE_SEARCH_SUGGESTIONS =
            new BooleanSetting("hushgram_hide_search_suggestions", FALSE);

    /**
     * The You may also like block {@link app.hushgram.extension.instagram.explore.SearchRecommendations}
     * leaves out of the end of search results. The results stay. Off to start.
     */
    public static final BooleanSetting HIDE_SEARCH_RECOMMENDATIONS =
            new BooleanSetting("hushgram_hide_search_recommendations", FALSE);

    /**
     * Search results keep only the posts Instagram dates from {@link #SEARCH_DATE_FROM} through
     * {@link #SEARCH_DATE_TO} ({@link app.hushgram.extension.instagram.explore.SearchDates}, #898).
     * It filters what Instagram sent back. Off to start.
     */
    public static final BooleanSetting FILTER_SEARCH_BY_DATE =
            new BooleanSetting("hushgram_filter_search_by_date", FALSE);

    /** The first day search results keep, saved as yyyy-MM-dd, or blank for today. */
    public static final StringSetting SEARCH_DATE_FROM =
            new StringSetting("hushgram_search_date_from", "", parent(FILTER_SEARCH_BY_DATE));

    /** The last day search results keep, saved as yyyy-MM-dd, or blank for today. */
    public static final StringSetting SEARCH_DATE_TO =
            new StringSetting("hushgram_search_date_to", "", parent(FILTER_SEARCH_BY_DATE));

    /**
     * A keyword search's results open on the Accounts tab where Instagram opens them on For you
     * ({@link app.hushgram.extension.instagram.explore.SearchTabs}, #1079). Read each time a results
     * screen opens. Off to start.
     */
    public static final BooleanSetting SEARCH_ACCOUNTS_FIRST =
            new BooleanSetting("hushgram_search_accounts_first", FALSE);

    /**
     * A calendar button on the top bar of search results that picks the {@link #SEARCH_DATE_FROM} and
     * {@link #SEARCH_DATE_TO} days and turns {@link #FILTER_SEARCH_BY_DATE} on, or off with Any date
     * ({@link app.hushgram.extension.instagram.explore.SearchDateButton}, #898). Read as the bar is
     * built. Off to start.
     */
    public static final BooleanSetting SEARCH_DATE_BUTTON =
            new BooleanSetting("hushgram_search_date_button", FALSE);

    /**
     * What you open from search stays out of Recent, in the app's cache and on Instagram's side
     * ({@link app.hushgram.extension.instagram.explore.RecentSearches}). Read at each save. Off to start.
     */
    public static final BooleanSetting DONT_SAVE_RECENT_SEARCHES =
            new BooleanSetting("hushgram_dont_save_recent_searches", FALSE);

    /**
     * Search doesn't ask Instagram for suggestions while you type, only shows results once you tap
     * search on the keyboard (#1198, {@link app.hushgram.extension.instagram.explore.RecentSearches#lookUp}).
     * Read at each fetch. Off to start.
     */
    public static final BooleanSetting SEARCH_ON_SUBMIT =
            new BooleanSetting("hushgram_search_on_submit", FALSE);

    /**
     * Search's empty screen lists every recent search instead of the first few, with See all still
     * there ({@link app.hushgram.extension.instagram.explore.RecentSearches#shown}). Read each time
     * the screen is built. Off to start.
     */
    public static final BooleanSetting SHOW_ALL_RECENT_SEARCHES =
            new BooleanSetting("hushgram_show_all_recent_searches", FALSE);

    /**
     * Search's empty screen leaves out its Recent group when Instagram draws it as a row of story
     * circles, header and all (#1014, {@link app.hushgram.extension.instagram.explore.RecentSearches#hidesStoryRow}).
     * Recent searches drawn as a list stay. Read each time the screen is built. Off to start.
     */
    public static final BooleanSetting HIDE_SEARCH_RECENT_STORIES =
            new BooleanSetting("hushgram_hide_search_recent_stories", FALSE);

    /**
     * Explore asks for the grid that isn't personalized each time it opens, on any account (#311),
     * and the ten-minute switch back is skipped. Instagram only promises that grid in the EU
     * ({@link app.hushgram.extension.instagram.explore.ExploreMenu}). Read each time Explore
     * resumes. Off to start.
     */
    public static final BooleanSetting EXPLORE_WITHOUT_PERSONALIZATION =
            new BooleanSetting("hushgram_explore_without_personalization", FALSE);

    /**
     * The menu button on Explore's top bar that picks the personalized or the other grid, where
     * Instagram shows one (the EU). Read as the bar is built. Off to start.
     */
    public static final BooleanSetting HIDE_EXPLORE_MENU =
            new BooleanSetting("hushgram_hide_explore_menu", FALSE);

    /**
     * A map button on the Search tab's top bar that opens Instagram's own map and its place search
     * (#953). Read as the bar is bound and when settings close. Off to start.
     */
    public static final BooleanSetting SEARCH_MAP_BUTTON =
            new BooleanSetting("hushgram_search_map_button", FALSE);

    /**
     * The search box on the Search tab's top bar in the middle of the bar, with room above it under the status bar
     * ({@link app.hushgram.extension.instagram.explore.SearchBoxRoom}, #1218). Read as the bar is bound, each time it
     * lays out anew and when settings close. Off to start.
     */
    public static final BooleanSetting SEARCH_BOX_ROOM =
            new BooleanSetting("hushgram_search_box_room", FALSE);

    /**
     * The row of notes at the top of your messages, its Map bubble included
     * ({@link app.hushgram.extension.instagram.direct.NotesRow}). Read each time Instagram works out
     * your messages again, so a change shows the next time they update. Off to start.
     */
    public static final BooleanSetting HIDE_NOTES_ROW =
            new BooleanSetting("hushgram_hide_notes_row", FALSE);

    /**
     * Only the Map bubble in the row of notes
     * ({@link app.hushgram.extension.instagram.direct.NotesRow#mapShown}). Read each time Instagram
     * works out the row's items again. Off to start.
     */
    public static final BooleanSetting HIDE_NOTES_MAP =
            new BooleanSetting("hushgram_hide_notes_map", FALSE);

    /**
     * Instagram's introduction to the map, which a fresh install shows on opening Messages or the map, counted as
     * already seen ({@link app.hushgram.extension.instagram.direct.NotesRow#mapIntroShown}, #995). Read each time
     * Instagram asks whether to show it. Off to start.
     */
    public static final BooleanSetting SKIP_MAP_INTRO =
            new BooleanSetting("hushgram_skip_map_intro", FALSE);

    /**
     * The top of your messages split into three stacks, Instants, Notes and Stories
     * ({@link app.hushgram.extension.instagram.direct.SplitNotesRow}). Instagram reads its test once
     * when your messages are first set up, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting SPLIT_NOTES_ROW =
            new BooleanSetting("hushgram_split_notes_row", FALSE, true);

    /**
     * The Primary and General tabs at the top of your messages, the ones professional accounts get
     * ({@link app.hushgram.extension.instagram.direct.InboxTabs}). Instagram reads its test when
     * your messages are first set up and when the app starts, so a change takes a restart. Off to
     * start.
     */
    public static final BooleanSetting INBOX_TABS =
            new BooleanSetting("hushgram_inbox_tabs", FALSE, true);

    /**
     * The search bar at the top of your messages, the Meta AI one included
     * ({@link app.hushgram.extension.instagram.direct.InboxSearchBar}). Read each time Instagram
     * works out your messages again, so a change shows the next time they update. Off to start.
     */
    public static final BooleanSetting HIDE_INBOX_SEARCH =
            new BooleanSetting("hushgram_hide_inbox_search", FALSE);

    /**
     * The Accounts to follow section under your chats
     * ({@link app.hushgram.extension.instagram.direct.InboxSuggestions}). Read each time your
     * messages build that section. Its row tells you to restart Instagram to see the change, so
     * the restart card comes up too. Off to start.
     */
    public static final BooleanSetting HIDE_INBOX_SUGGESTIONS =
            new BooleanSetting("hushgram_hide_inbox_suggestions", FALSE, true);

    /**
     * The New message button in the top bar of your messages
     * ({@link app.hushgram.extension.instagram.direct.NewMessageButton}, #762). Read each time the
     * bar binds its buttons. Off to start.
     */
    public static final BooleanSetting HIDE_NEW_MESSAGE_BUTTON =
            new BooleanSetting("hushgram_hide_new_message_button", FALSE);

    /**
     * The Suggested people on the New message screen and the new group picker
     * ({@link app.hushgram.extension.instagram.direct.NewMessageSuggestions}, #762). Read each
     * time a picker fills its rows, and a search still lists its matches. Off to start.
     */
    public static final BooleanSetting HIDE_NEW_MESSAGE_SUGGESTIONS =
            new BooleanSetting("hushgram_hide_new_message_suggestions", FALSE);

    /**
     * Instants, Instagram's no-edit camera for friends, everywhere Instagram offers it
     * ({@link app.hushgram.extension.instagram.direct.Instants}). Instagram settles what it shows when
     * it starts, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting HIDE_INSTANTS =
            new BooleanSetting("hushgram_hide_instants", FALSE, true);

    /**
     * The "add Instants" card the stack of Instants in your messages shows while no friend has an
     * Instant for you ({@link app.hushgram.extension.instagram.direct.Instants#hideEmptyStack},
     * #1269). Read each time the stack gets a new state, and the stack holds the one it has until
     * it changes, so a change takes a restart. Instants stays. Off to start.
     */
    public static final BooleanSetting HIDE_EMPTY_INSTANTS =
            new BooleanSetting("hushgram_hide_empty_instants", FALSE, true);

    /**
     * Closing the Instants viewer after the last friend's Instant, where Instagram switches to its
     * camera and asks for the camera and microphone
     * ({@link app.hushgram.extension.instagram.direct.Instants#closeAtEnd}, #1269). Read each time
     * the viewer reaches the end. Off to start.
     */
    public static final BooleanSetting CLOSE_INSTANTS_AT_END =
            new BooleanSetting("hushgram_close_instants_at_end", FALSE);

    /**
     * The New group button beside the share sheet's search bar, whichever form Instagram gives it,
     * and the button that sends to the people you picked there as a group. Off to start.
     */
    public static final BooleanSetting HIDE_SHARE_SHEET_GROUP =
            new BooleanSetting("hushgram_hide_share_sheet_group", FALSE);

    /** The search bar at the top of the share sheet (#545). Off to start. */
    public static final BooleanSetting HIDE_SHARE_SHEET_SEARCH =
            new BooleanSetting("hushgram_hide_share_sheet_search", FALSE);

    /**
     * The people on the share sheet while its search bar is empty (#899,
     * {@link app.hushgram.extension.instagram.share.ShareSheet#people}): they show once you type.
     * With {@link #HIDE_SHARE_SHEET_SEARCH} on too they stay, since there's nowhere to type. Off to start.
     */
    public static final BooleanSetting HIDE_SHARE_SHEET_PEOPLE =
            new BooleanSetting("hushgram_hide_share_sheet_people", FALSE);

    /**
     * Under {@link #HIDE_SHARE_SHEET_PEOPLE} (#1074): once you've searched on a share sheet, its people
     * stay for the rest of that sheet, so the ones you ticked don't vanish when Instagram clears the
     * search. Off to start.
     */
    public static final BooleanSetting SHARE_SHEET_PEOPLE_AFTER_SEARCH =
            new BooleanSetting("hushgram_share_sheet_people_after_search", FALSE, parent(HIDE_SHARE_SHEET_PEOPLE));

    /**
     * The buttons the share sheet leaves out of its row of round buttons under the people, by the
     * name the sheet gives each, comma separated ({@link app.hushgram.extension.instagram.share.ShareSheetActions},
     * #252). Empty hides none, so every button shows to start.
     */
    public static final StringSetting HIDDEN_SHARE_SHEET_BUTTONS =
            new StringSetting("hushgram_hidden_share_sheet_buttons", "");

    /**
     * As many people as fit in the popup's box in the row a long press on Share opens, where
     * Instagram shows four (discussion #811, {@link app.hushgram.extension.instagram.share.QuickSend}).
     * Off to start.
     */
    public static final BooleanSetting MORE_QUICK_SEND_PEOPLE =
            new BooleanSetting("hushgram_more_quick_send_people", FALSE);

    /**
     * The row of people a long press on Share opens, for accounts Instagram's server test leaves it
     * off for (#889, {@link app.hushgram.extension.instagram.share.QuickSend#enabled}). Read each
     * time the Share button is set up or pressed. Off to start.
     */
    public static final BooleanSetting QUICK_SEND =
            new BooleanSetting("hushgram_quick_send", FALSE);

    /**
     * The Repost button under posts and beside reels, with its count: every post and reel reads as
     * one that can't be reposted ({@link app.hushgram.extension.instagram.share.RepostButton}).
     * Nothing Instagram stores is written, so off or paused, Repost is back on the next post drawn.
     * Off to start.
     */
    public static final BooleanSetting HIDE_REPOST_BUTTON =
            new BooleanSetting("hushgram_hide_repost_button", FALSE);

    /**
     * Feed's action rows and the reels leave out the Share button and its count
     * ({@link app.hushgram.extension.instagram.share.ShareButton}). Read as each row's state is
     * built and as each reel is drawn, so a post or reel already on screen changes the next time
     * it's drawn. Off to start.
     */
    public static final BooleanSetting HIDE_SHARE_BUTTON =
            new BooleanSetting("hushgram_hide_share_button", FALSE);

    /**
     * The space Instagram leaves under its tab bar for a navigation bar the phone says isn't there:
     * when the phone reports no bottom inset, Instagram's guess from the system's navigation bar
     * height becomes 0 ({@link app.hushgram.extension.instagram.misc.BottomSpace}). Read each time
     * Instagram lays out its window's insets. Off to start.
     */
    public static final BooleanSetting REMOVE_BOTTOM_SPACE =
            new BooleanSetting("hushgram_remove_bottom_space", FALSE, true);

    /**
     * Instagram's phone layout on a foldable or tablet, with the tab bar at the bottom: every window
     * sorts as narrow and the hinge sensor is left out
     * ({@link app.hushgram.extension.instagram.misc.PhoneLayout}). Instagram decides its layout as
     * it starts, so a change needs a restart. Off to start.
     */
    public static final BooleanSetting PHONE_LAYOUT =
            new BooleanSetting("hushgram_phone_layout", FALSE, true);

    /**
     * Under {@link #PHONE_LAYOUT}: on a big screen turned sideways, Instagram's main screen keeps a phone's width in
     * the middle, the page's color on each side ({@link app.hushgram.extension.instagram.misc.PhoneColumn}, #1219).
     * It follows the phone layout the Glass tab bar gives a tablet too. Read as the screen resumes, turns or gets the
     * focus back, so it needs no restart. Off to start.
     */
    public static final BooleanSetting PHONE_WIDTH_IN_LANDSCAPE =
            new BooleanSetting("hushgram_phone_width_in_landscape", FALSE, parent(PHONE_LAYOUT));

    /**
     * Instagram's tab bar is drawn as a floating, rounded glass pill
     * ({@link app.hushgram.extension.instagram.misc.GlassTabBar}). Instagram builds the bar as it
     * starts, so a change takes a restart. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR =
            new BooleanSetting("hushgram_glass_tab_bar", FALSE, true);

    /**
     * The status bar and the navigation bar hide while Reels shows, in the Reels tab and in the full
     * screen viewer a reel opens from anywhere
     * ({@link app.hushgram.extension.instagram.reels.FullScreenBars}). A swipe from the edge brings them
     * back for a moment. Off to start.
     */
    public static final BooleanSetting FULL_SCREEN_REELS =
            new BooleanSetting("hushgram_full_screen_reels", FALSE);

    /**
     * Under {@link #FULL_SCREEN_REELS}: a reel whose shape is close to the screen's fills it, cut a
     * little at the sides, instead of fitting with black bars above and below (#288,
     * {@link app.hushgram.extension.instagram.reels.ReelFill}). Rests while {@link #FIT_REEL_SCREEN} is on,
     * which wins over it, so the two can't both look on (#755). Off to start.
     */
    public static final BooleanSetting FILL_REEL_SCREEN =
            new BooleanSetting("hushgram_fill_reel_screen", FALSE, new Setting.Availability() {
                @Override public boolean isAvailable() {
                    return FULL_SCREEN_REELS.savedValue() && FULL_SCREEN_REELS.isAvailable()
                            && !Settings.FIT_REEL_SCREEN.savedValue();
                }

                @Override public List<Setting<?>> getParentSettings() {
                    return Collections.singletonList(FULL_SCREEN_REELS);
                }
            });

    /**
     * Every reel fits inside the viewer, with bars where its shape differs from the screen's, so
     * nothing is cut at the sides (piko #2183,
     * {@link app.hushgram.extension.instagram.reels.ReelFill#fit}). Works without
     * {@link #FULL_SCREEN_REELS} and wins over {@link #FILL_REEL_SCREEN}. Off to start.
     */
    public static final BooleanSetting FIT_REEL_SCREEN =
            new BooleanSetting("hushgram_fit_reel_screen", FALSE);

    /**
     * A video reel stays black until its video starts instead of showing its cover picture first (#740,
     * {@link app.hushgram.extension.instagram.reels.ReelCover}). A cover Instagram puts on top stays, and so
     * does a photo's or a carousel's playing a song, since that picture is the whole reel (#1028). Read as
     * each reel binds, so no restart. Off to start.
     */
    public static final BooleanSetting HIDE_REEL_COVER =
            new BooleanSetting("hushgram_hide_reel_cover", FALSE);

    /** The same on Home, while its tab is selected and Reels isn't showing. Off to start. */
    public static final BooleanSetting FULL_SCREEN_HOME =
            new BooleanSetting("hushgram_full_screen_home", FALSE);

    /** The same on your messages and in a chat (#288). Off to start. */
    public static final BooleanSetting FULL_SCREEN_MESSAGES =
            new BooleanSetting("hushgram_full_screen_messages", FALSE);

    /** The same while a story shows, wherever it opened from (#187). Off to start. */
    public static final BooleanSetting FULL_SCREEN_STORIES =
            new BooleanSetting("hushgram_full_screen_stories", FALSE);

    /** The same on Explore, while its tab is selected and Reels isn't showing (#187). Off to start. */
    public static final BooleanSetting FULL_SCREEN_EXPLORE =
            new BooleanSetting("hushgram_full_screen_explore", FALSE);

    /** The same on your profile, while its tab is selected (#187). Off to start. */
    public static final BooleanSetting FULL_SCREEN_PROFILE =
            new BooleanSetting("hushgram_full_screen_profile", FALSE);

    /**
     * Home's feed runs up behind the status bar instead of stopping under a strip of its own color, with
     * Home's top bar kept clear of the clock (#919, {@link
     * app.hushgram.extension.instagram.reels.StatusBarRoom}). Every other screen keeps Instagram's room
     * for the bar. Read as the screen changes, so no restart. Off to start.
     */
    public static final BooleanSetting SEE_THROUGH_STATUS_BAR =
            new BooleanSetting("hushgram_see_through_status_bar", FALSE);

    /**
     * The same on Reels (discussion #1078): a reel runs up behind the clock under a soft dark shade that keeps
     * the clock readable, with the Reels top bar moved below it. Full screen Reels hides the bar instead, so it
     * wins while on. Off to start. Flipping it offers Restart now: the Reels viewer hears the status bar's
     * height once, as it's built, and HushGram can only tell it a new one later while a Full screen or
     * See-through switch was already on when it was built, so turned on from all off it showed nothing until
     * Instagram restarted (S22, 458).
     */
    public static final BooleanSetting SEE_THROUGH_STATUS_BAR_REELS =
            new BooleanSetting("hushgram_see_through_status_bar_reels", FALSE, true);

    /**
     * Light bars on Reels (#1173): in Instagram's light theme the Reels tab keeps the light status bar, tab bar
     * and navigation bar the other tabs wear, instead of turning them black
     * ({@link app.hushgram.extension.instagram.reels.ReelsLightBars}). See-through status bar on Reels wins
     * while on. Read each time the tab comes to the front, so no restart. Off to start.
     */
    public static final BooleanSetting REELS_LIGHT_BARS =
            new BooleanSetting("hushgram_reels_light_bars", FALSE);

    /**
     * Space above the tab bar (#1092): how many dp a reel and its name, caption, buttons and seek bar keep above the
     * tab bar, from a slider ({@link app.hushgram.extension.instagram.misc.ReelGap}). 0, the start, is where
     * Instagram puts them. Read as the screen is drawn, so no restart.
     */
    public static final IntegerSetting REEL_TAB_BAR_GAP =
            new IntegerSetting("hushgram_reel_tab_bar_gap", 0, false).withRange(0, 60);

    /**
     * Stories over the whole screen (#436): on a screen taller than 9:16 a story shows behind the
     * reply bar, the way it does on a shorter phone, instead of as a rounded card above it. It's laid
     * out that way as the story opens, and a reel shared to a story keeps its whole 9:16 frame across
     * the screen's width (#618). Off to start.
     */
    public static final BooleanSetting FILL_STORY_SCREEN =
            new BooleanSetting("hushgram_fill_story_screen", FALSE);

    /**
     * Which bars the full screen switches above hide (#231): both to start, or only the status bar or
     * only the navigation bar ({@link app.hushgram.extension.instagram.reels.HiddenBars}). Read each
     * time a screen hides them.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.reels.HiddenBars> FULL_SCREEN_HIDES =
            new EnumSetting<>("hushgram_full_screen_hides",
                    app.hushgram.extension.instagram.reels.HiddenBars.BOTH,
                    parentsAny(FULL_SCREEN_REELS, FULL_SCREEN_HOME, FULL_SCREEN_MESSAGES, FULL_SCREEN_STORIES,
                            FULL_SCREEN_EXPLORE, FULL_SCREEN_PROFILE));

    /**
     * Under {@link #GLASS_TAB_BAR}: the pill blurs what's behind it, on Android 12 and newer. Off, or
     * on an older Android, it's a frosted tint without the blur.
     */
    public static final BooleanSetting GLASS_TAB_BAR_BLUR =
            new BooleanSetting("hushgram_glass_tab_bar_blur", TRUE, true, parent(GLASS_TAB_BAR));

    /**
     * Reels keep Instagram's own choice of video view while the glass is on, so an HDR reel stays on the
     * SurfaceView that's the only view HDR renders on (#1209). The glass can't read that view, so over Reels
     * the pill takes the firmer frosted tint it has with the blur off. Feed and stories keep the live blur.
     * The switches that act on the reel itself (holding HDR back, the reel edges and bars' blur, ambient light)
     * still keep it on a TextureView ({@link app.hushgram.extension.instagram.media.VideoSurface}). Off to start.
     */
    public static final BooleanSetting GLASS_KEEP_REEL_HDR =
            new BooleanSetting("hushgram_glass_keep_reel_hdr", FALSE);

    /**
     * Under {@link #GLASS_TAB_BAR_BLUR}: how far the pill blurs what's behind it, in dp, from a slider
     * (#289, #391). Starts at {@link app.hushgram.extension.instagram.misc.GlassTabBar#BLUR_DP}. Read as each frame records the backdrop,
     * so a change shows on the bar without a restart.
     */
    public static final IntegerSetting GLASS_TAB_BAR_BLUR_RADIUS =
            new IntegerSetting("hushgram_glass_tab_bar_blur_radius",
                    app.hushgram.extension.instagram.misc.GlassTabBar.BLUR_DP, false, parent(GLASS_TAB_BAR_BLUR))
                    .withRange(2, 48);

    /**
     * Under {@link #GLASS_TAB_BAR}: Home and the other tabs run down behind the bar, so the glass has
     * the real content to blur and no strip of Instagram's own colour sits behind the pill. Reels keeps
     * its own controls above the pill. Off, the content stops above the bar.
     */
    public static final BooleanSetting GLASS_TAB_BAR_FLOAT =
            new BooleanSetting("hushgram_glass_tab_bar_float", TRUE, true, parent(GLASS_TAB_BAR));

    /**
     * The Reels tab's video runs full screen behind the tab bar, like Home, with the caption, buttons and seek
     * bar raised clear of it. With {@link #GLASS_TAB_BAR} on it's under {@link #GLASS_TAB_BAR_FLOAT} (#372): off,
     * the reel stops above the pill's slot, and it's read each frame, so a change shows without a restart. With
     * the glass off it's for Instagram's own floating bar, so it needs {@link #TAB_BAR_LAYOUT} left to Instagram
     * (#1187): off, Instagram's black band stays under the reel, and Instagram asks for its bar each time Reels
     * opens, so a change shows the next time you go there.
     */
    public static final BooleanSetting GLASS_TAB_BAR_REELS_BEHIND =
            new BooleanSetting("hushgram_glass_tab_bar_reels_behind", FALSE, new Setting.Availability() {
                @Override public boolean isAvailable() {
                    if (GLASS_TAB_BAR.savedValue()) return GLASS_TAB_BAR_FLOAT.savedValue() && GLASS_TAB_BAR_FLOAT.isAvailable();
                    return Settings.TAB_BAR_LAYOUT.savedValue() == app.hushgram.extension.instagram.reels.TabBarLayoutChoice.INSTAGRAM;
                }

                // With the glass off nothing above it is a switch to turn on.
                @Override public List<Setting<?>> getParentSettings() {
                    return GLASS_TAB_BAR.savedValue() ? Collections.singletonList(GLASS_TAB_BAR_FLOAT) : Collections.emptyList();
                }
            });

    /**
     * Under {@link #GLASS_TAB_BAR}: a light tick each time the highlight slides across a tab, so the
     * buzz follows the bar as it moves, whether you tapped a tab or swiped to another screen.
     */
    public static final BooleanSetting GLASS_TAB_BAR_HAPTICS =
            new BooleanSetting("hushgram_glass_tab_bar_haptics", TRUE, true, parent(GLASS_TAB_BAR));

    /**
     * Scrolling a list down slides the tab bar off the bottom of the screen, and scrolling up, reaching the
     * top, changing tab or pressing Back brings it back. The glass pill
     * ({@link app.hushgram.extension.instagram.misc.GlassTabBar}) or, with {@link #GLASS_TAB_BAR} off,
     * Instagram's own bar, whose room the screens take while it's away (#343), so it isn't under the glass
     * switch. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_HIDE_ON_SCROLL =
            new BooleanSetting("hushgram_glass_tab_bar_hide_on_scroll", FALSE, true);

    /**
     * A finger put on the tab bar and slid sideways carries a highlight, and lifting it opens the tab under
     * it ({@link app.hushgram.extension.instagram.misc.GlassTabSlide}, #136). On the glass pill or, with
     * {@link #GLASS_TAB_BAR} off, on Instagram's own bar (#201), so it isn't under the glass switch. Taps
     * and long presses on a tab stay Instagram's. Read as the bar is built, so a change asks for a restart.
     * Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_SLIDE =
            new BooleanSetting("hushgram_glass_tab_bar_slide", FALSE, true);

    /**
     * Under {@link #GLASS_TAB_BAR}: the liquid glass look (#65). The pill and its highlight are fully round,
     * Search sits in a glass circle of its own beside the pill, and with {@link #GLASS_TAB_BAR_HIDE_ON_SCROLL}
     * off, scrolling a list down shrinks the bar to the tab you're on and Search
     * ({@link app.hushgram.extension.instagram.misc.GlassTabBar}). Read as the bar is built, so a change asks
     * for a restart. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_LIQUID =
            new BooleanSetting("hushgram_glass_tab_bar_liquid", FALSE, true, parent(GLASS_TAB_BAR));

    /**
     * Under {@link #GLASS_TAB_BAR_LIQUID}: scrolling a list down leaves the liquid pill full size rather than
     * shrinking it to the tab you're on and Search (#256). Hide the tab bar as you scroll and the Reels wait
     * still work as set. Read as the bar is built, so a change asks for a restart. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_KEEP_SIZE =
            new BooleanSetting("hushgram_glass_tab_bar_keep_size", FALSE, true, parent(GLASS_TAB_BAR_LIQUID));

    /**
     * Under {@link #GLASS_TAB_BAR_LIQUID}: Search stays in the pill with the other tabs, where Instagram put it,
     * rather than in a glass circle of its own beside the pill (#875). The compact row then shrinks to whichever
     * tab you're on, Search too. Read as the bar is built, so a change asks for a restart. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_SEARCH_IN_PILL =
            new BooleanSetting("hushgram_glass_tab_bar_search_in_pill", FALSE, true, parent(GLASS_TAB_BAR_LIQUID));

    /**
     * Under {@link #GLASS_TAB_BAR_LIQUID}: a finger held on the bubble, or sliding it across the tabs, swells it
     * and makes its lens bend what's behind it harder, the way glass does under a fingertip (#705). It eases back
     * once the finger lifts. The lens needs Blur behind the tab bar and Android 13 or newer, and without them the
     * bubble only swells ({@link app.hushgram.extension.instagram.misc.GlassTabBar}). Read as the bar is built,
     * so a change asks for a restart. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_HOLD_LENS =
            new BooleanSetting("hushgram_glass_tab_bar_hold_lens", FALSE, true, parent(GLASS_TAB_BAR_LIQUID));

    /**
     * With {@link #GLASS_TAB_BAR_LIQUID} off: scrolling a list down makes the standard pill smaller, and
     * scrolling up or changing tab brings it back to full size (#638). Hide the tab bar as you scroll takes
     * over when it's on, and the choice rests while the liquid look is on. Read as the bar is built, so a
     * change asks for a restart. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_SHRINK_ON_SCROLL =
            new BooleanSetting("hushgram_glass_tab_bar_shrink_on_scroll", FALSE, true, new Setting.Availability() {
                @Override public boolean isAvailable() {
                    return GLASS_TAB_BAR.savedValue() && !GLASS_TAB_BAR_LIQUID.savedValue();
                }

                @Override public List<Setting<?>> getParentSettings() {
                    return Collections.singletonList(GLASS_TAB_BAR);
                }
            });

    /**
     * With {@link #GLASS_TAB_BAR_LIQUID} off: the Material look (#720). The pill is drawn the way Material 3
     * Expressive's floating bars are, solid in the phone's own colors with fully round ends and a round marker
     * on the tab you're on, and no blur, sheen or rim ({@link app.hushgram.extension.instagram.misc.GlassTabBar#materialColors}).
     * Read as the bar is built, so a change asks for a restart. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_MATERIAL =
            new BooleanSetting("hushgram_glass_tab_bar_material", FALSE, true, new Setting.Availability() {
                @Override public boolean isAvailable() {
                    return GLASS_TAB_BAR.savedValue() && !GLASS_TAB_BAR_LIQUID.savedValue();
                }

                @Override public List<Setting<?>> getParentSettings() {
                    return Collections.singletonList(GLASS_TAB_BAR);
                }
            });

    /**
     * Under {@link #GLASS_TAB_BAR_BLUR}: the pill's rim bends what's behind it the way the edge of real glass
     * does, so what passes under the edge shows mirrored and upside down (#369). The liquid pill and the
     * standard one both bend (#391), and only where the pill is blurred. Android 13 and newer, where the bar
     * can run a shader. Read as the bar is built, so a change asks for a restart. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_REFRACT =
            new BooleanSetting("hushgram_glass_tab_bar_refract", FALSE, true, parent(GLASS_TAB_BAR_BLUR));

    /**
     * Under {@link #GLASS_TAB_BAR_HAPTICS}: which tick plays ({@link app.hushgram.extension.instagram.misc.HapticStyle}).
     * Starts on the phone's own click. A choice because only a hand can say which feels right.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.misc.HapticStyle> GLASS_TAB_BAR_HAPTIC_STYLE =
            new EnumSetting<>("hushgram_glass_tab_bar_haptic_style",
                    app.hushgram.extension.instagram.misc.HapticStyle.SYSTEM, parent(GLASS_TAB_BAR_HAPTICS));

    /**
     * Under {@link #GLASS_TAB_BAR_HAPTICS}: how hard the tick is, in percent of the tick its style has always
     * played, from a slider (#640). A motor that runs at only one strength gets a longer tick above 100%
     * instead. Read at each tick, so a change shows without a restart.
     */
    public static final IntegerSetting GLASS_TAB_BAR_HAPTIC_STRENGTH =
            new IntegerSetting("hushgram_glass_tab_bar_haptic_strength_percent", 100, false, parent(GLASS_TAB_BAR_HAPTICS))
                    .withRange(25, 200);

    /**
     * Under {@link #GLASS_TAB_BAR}: the phone's key click each time the highlight moves to another tab (#640),
     * whether the phone's own touch sounds are on or not. Silent and vibrate mode keep it quiet. Read at each
     * tab change, so a change shows without a restart. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_TAP_SOUND =
            new BooleanSetting("hushgram_glass_tab_bar_tap_sound", FALSE, false, parent(GLASS_TAB_BAR));

    /** Under {@link #GLASS_TAB_BAR_TAP_SOUND}: how loud the click is, in percent, from a slider (#640). */
    public static final IntegerSetting GLASS_TAB_BAR_TAP_SOUND_VOLUME =
            new IntegerSetting("hushgram_glass_tab_bar_tap_sound_volume_percent", 70, false, parent(GLASS_TAB_BAR_TAP_SOUND))
                    .withRange(10, 100);

    /**
     * Under {@link #GLASS_TAB_BAR}: how strong the pill's tint is, in percent of the look the bar has always
     * had, from a slider (#391). Lower is clearer, higher more frosted. Read as the pill draws, so a change
     * shows on the bar without a restart.
     */
    public static final IntegerSetting GLASS_TAB_BAR_OPACITY =
            new IntegerSetting("hushgram_glass_tab_bar_opacity_percent", 100, false, parent(GLASS_TAB_BAR))
                    .withRange(0, 150);

    /**
     * Under {@link #GLASS_TAB_BAR}: the color the pill's glass is tinted ({@link app.hushgram.extension.instagram.misc.GlassTint},
     * #875). Starts on Instagram's own colors, the glass the bar has always had. The Material look draws the pill in
     * its own colors, so the choice rests while that's on, unless the liquid look, which wins over it, is on too.
     * Read as the pill draws, so a change shows on the bar without a restart.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.misc.GlassTint> GLASS_TAB_BAR_TINT =
            new EnumSetting<>("hushgram_glass_tab_bar_tint",
                    app.hushgram.extension.instagram.misc.GlassTint.INSTAGRAM, false, glassTintAvailability());

    /**
     * The color typed for Custom under {@link #GLASS_TAB_BAR_TINT} (#875), {@code #RRGGBB}. Empty to start, which
     * leaves Custom on Instagram's colors. Rests with the tint, and shows on the bar without a restart.
     */
    public static final StringSetting GLASS_TAB_BAR_TINT_CUSTOM =
            new StringSetting("hushgram_glass_tab_bar_tint_custom", "", false, glassTintAvailability());

    /** The glass tab bar on, and the pill not drawn by the Material look in its own colors (#875). */
    private static Setting.Availability glassTintAvailability() {
        return new Setting.Availability() {
            @Override public boolean isAvailable() {
                return GLASS_TAB_BAR.savedValue() && (GLASS_TAB_BAR_LIQUID.savedValue() || !GLASS_TAB_BAR_MATERIAL.savedValue());
            }

            @Override public List<Setting<?>> getParentSettings() {
                return Collections.singletonList(GLASS_TAB_BAR);
            }
        };
    }

    /**
     * Under {@link #GLASS_TAB_BAR_REFRACT}: how far the pill's rim bends what's behind it, in percent of the
     * bend it has always had, from a slider (#391). Zero leaves the backdrop straight, higher bends it harder.
     * Read as the pill draws, so a change shows on the bar without a restart.
     */
    public static final IntegerSetting GLASS_TAB_BAR_REFRACT_STRENGTH =
            new IntegerSetting("hushgram_glass_tab_bar_refract_strength_percent", 100, false, parent(GLASS_TAB_BAR_REFRACT))
                    .withRange(0, 200);

    /**
     * Under {@link #GLASS_TAB_BAR}: the thin rim round the pill and its highlight comes off (#875). Read as the
     * pill draws, so a change shows at once. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_HIDE_OUTLINE =
            new BooleanSetting("hushgram_glass_tab_bar_hide_outline", FALSE, parent(GLASS_TAB_BAR));

    /**
     * Under {@link #GLASS_TAB_BAR}: the highlight round the tab you're on is dark grey in place of light glass
     * ({@link app.hushgram.extension.instagram.misc.GlassTabBar#highlight}, #1257). Read as the pill draws, so a
     * change shows at once. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_DARK_BUBBLE =
            new BooleanSetting("hushgram_glass_tab_bar_dark_bubble", FALSE, parent(GLASS_TAB_BAR));

    /**
     * Under {@link #GLASS_TAB_BAR}: the room between the pill and the screen's sides, in percent of the room it has
     * always had, from a slider (#875). Zero runs the pill to the edges, and up to 500 pulls a pill of four tabs or
     * fewer in further (#1141). Read as the bar lays out, so a change shows without a restart.
     */
    public static final IntegerSetting GLASS_TAB_BAR_SIDE_MARGIN =
            new IntegerSetting("hushgram_glass_tab_bar_side_margin_percent", 100, false, parent(GLASS_TAB_BAR))
                    .withRange(0, 500);

    /**
     * Under {@link #GLASS_TAB_BAR}: where the pill sits across the screen (#1133). In the middle as it always has, or
     * against the left or the right side with the room Side margin gives both sides all on the other one
     * ({@link app.hushgram.extension.instagram.misc.GlassTabBar#pillSides}). Read as the bar lays out.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.misc.GlassPillSide> GLASS_TAB_BAR_PILL_SIDE =
            new EnumSetting<>("hushgram_glass_tab_bar_pill_side", app.hushgram.extension.instagram.misc.GlassPillSide.MIDDLE,
                    false, parent(GLASS_TAB_BAR));

    /**
     * Under {@link #GLASS_TAB_BAR_BLUR}: how strong the colours of what's blurred behind the pill come through, in
     * percent, from a slider (#875). 100 keeps them as they are, 150 is the look it has always had, 0 is grey.
     * Read as each frame records the backdrop.
     */
    public static final IntegerSetting GLASS_TAB_BAR_SATURATION =
            new IntegerSetting("hushgram_glass_tab_bar_saturation_percent", 150, false, parent(GLASS_TAB_BAR_BLUR))
                    .withRange(0, 300);

    /**
     * Under {@link #GLASS_TAB_BAR_LIQUID}: the bubble stretches toward the tab it's sliding to and settles back
     * round it, like a drop of liquid (#912). Read each frame. Off to start.
     */
    public static final BooleanSetting GLASS_TAB_BAR_STRETCH =
            new BooleanSetting("hushgram_glass_tab_bar_stretch", FALSE, parent(GLASS_TAB_BAR_LIQUID));

    /**
     * Home's header buttons, HushGram's own included, each sit on a round glass disc
     * ({@link app.hushgram.extension.instagram.misc.GlassScreens}, #912). Off to start.
     */
    public static final BooleanSetting GLASS_HOME_BUTTONS =
            new BooleanSetting("hushgram_glass_home_buttons", FALSE);

    /**
     * A story's bottom edge goes frosted, and its like and share buttons sit on glass discs
     * ({@link app.hushgram.extension.instagram.misc.GlassScreens}, #912). Off to start.
     */
    public static final BooleanSetting GLASS_STORY_EDGES =
            new BooleanSetting("hushgram_glass_story_edges", FALSE);

    /**
     * A reel's top and bottom edges blur softly over the video, which keeps its size, and the comment box under it
     * takes a glass pill ({@link app.hushgram.extension.instagram.misc.GlassScreens}, #912). Off to start.
     */
    public static final BooleanSetting GLASS_REEL_EDGES =
            new BooleanSetting("hushgram_glass_reel_edges", FALSE);

    /**
     * Home, Search and Explore get a frosted fade at the top and bottom of the screen, and Search's box takes a
     * glass pill ({@link app.hushgram.extension.instagram.misc.GlassScreens}, #912). Off to start.
     */
    public static final BooleanSetting GLASS_SCREEN_EDGES =
            new BooleanSetting("hushgram_glass_screen_edges", FALSE);

    /**
     * The share and comment sheets turn see-through with the screen behind them blurred, a playing reel
     * included ({@link app.hushgram.extension.instagram.misc.GlassScreens}, #912). Android 12 and newer blur;
     * older phones get the see-through sheet only. Off to start.
     */
    public static final BooleanSetting GLASS_SHEETS =
            new BooleanSetting("hushgram_glass_sheets", FALSE);

    /**
     * Activity, the screen the heart opens, gets the frosted fade under its top bar and over the tab bar
     * ({@link app.hushgram.extension.instagram.misc.GlassScreens}, #966). Off to start.
     */
    public static final BooleanSetting GLASS_ACTIVITY_EDGES =
            new BooleanSetting("hushgram_glass_activity_edges", FALSE);

    /**
     * Search's bar over Explore and a profile's top bar take the glass of Home's see-through top bar, with what scrolls
     * under them blurred in it ({@link app.hushgram.extension.instagram.misc.GlassScreens}, #1285). The Messages inbox's
     * bar takes it too, with its chats run on up under it, the first still showing below it. Read as the screens are
     * looked over, so a change shows at once. Off to start.
     */
    public static final BooleanSetting GLASS_SCREEN_TOP_BARS =
            new BooleanSetting("hushgram_glass_screen_top_bars", FALSE);

    /**
     * HushGram's own pop-up menus open on a pane of glass over a blur
     * ({@link app.hushgram.extension.instagram.misc.GlassMenu}, #966). Off to start.
     */
    public static final BooleanSetting GLASS_MENUS =
            new BooleanSetting("hushgram_glass_menus", FALSE);

    /**
     * Under {@link #GLASS_MENUS}: a brighter rim a full dp wide round the glass menus, so a dark menu stands off a
     * black screen (D#966). Read as each menu opens. Off to start.
     */
    public static final BooleanSetting GLASS_MENU_RIM =
            new BooleanSetting("hushgram_glass_menu_rim", FALSE, parent(GLASS_MENUS));

    /**
     * Under {@link #GLASS_MENUS}: HushGram's own dialogs (Refresh this list?, Start a voice call? and the rest painted
     * by {@link ScreenColors#dialog}) open on the menus' glass pane (D#1075). Read as each dialog opens. Off to start.
     */
    public static final BooleanSetting GLASS_DIALOGS =
            new BooleanSetting("hushgram_glass_dialogs", FALSE, parent(GLASS_MENUS));

    /**
     * HushGram's own toasts show just above the tab bar in its look, glass on the glass pill and the bar's colors on
     * Instagram's own bar, in place of Android's toast spot ({@link app.hushgram.extension.instagram.misc.BarToast},
     * #1084). Screens with no tab bar keep Android's toasts, and Instagram's own messages are left alone. Off to start.
     */
    public static final BooleanSetting TOASTS_ABOVE_TAB_BAR =
            new BooleanSetting("hushgram_toasts_above_tab_bar", FALSE);

    /**
     * Under {@link #TOASTS_ABOVE_TAB_BAR}: Instagram's own toasts show there too, the words of each in the same look,
     * as the patch hands every toast Instagram makes and shows to
     * {@link app.hushgram.extension.instagram.misc.BarToast#offer} (#1084). Read as each toast shows. Off to start.
     */
    public static final BooleanSetting INSTAGRAM_TOASTS_ABOVE_TAB_BAR =
            new BooleanSetting("hushgram_instagram_toasts_above_tab_bar", FALSE, parent(TOASTS_ABOVE_TAB_BAR));

    /** Where the steps the blur and opacity had before their sliders were saved (#391). */
    static final String OLD_GLASS_BLUR_KEY = "hushgram_glass_tab_bar_blur_strength";
    static final String OLD_GLASS_OPACITY_KEY = "hushgram_glass_tab_bar_opacity";

    static {
        carryOverGlassSteps();
    }

    /**
     * A step an older build saved becomes the value it drew, once, unless the slider already moved, and
     * its key goes. A second process can't save, so it leaves the step for the main one.
     */
    static void carryOverGlassSteps() {
        String blur = Setting.preferences.getString(OLD_GLASS_BLUR_KEY, "");
        Integer blurDp = app.hushgram.extension.instagram.misc.GlassBlur.dpOf(blur);
        if (!blur.isEmpty() && (blurDp == null || carryOver(GLASS_TAB_BAR_BLUR_RADIUS, blurDp))) {
            Setting.preferences.removeKey(OLD_GLASS_BLUR_KEY);
        }
        String opacity = Setting.preferences.getString(OLD_GLASS_OPACITY_KEY, "");
        Integer percent = app.hushgram.extension.instagram.misc.GlassOpacity.percentOf(opacity);
        if (!opacity.isEmpty() && (percent == null || carryOver(GLASS_TAB_BAR_OPACITY, percent))) {
            Setting.preferences.removeKey(OLD_GLASS_OPACITY_KEY);
        }
    }

    private static boolean carryOver(IntegerSetting slider, int value) {
        if (!slider.savedValue().equals(slider.defaultValue)) return true;
        return slider.save(value);
    }

    /**
     * Under {@link #GLASS_TAB_BAR}: how tall the pill is ({@link app.hushgram.extension.instagram.misc.GlassHeight}).
     * Starts on the height the bar has always had. A change shows after a restart, so it asks for one.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.misc.GlassHeight> GLASS_TAB_BAR_HEIGHT =
            new EnumSetting<>("hushgram_glass_tab_bar_height",
                    app.hushgram.extension.instagram.misc.GlassHeight.STANDARD, true, parent(GLASS_TAB_BAR));

    /**
     * Under {@link #GLASS_TAB_BAR}: how round the pill is ({@link app.hushgram.extension.instagram.misc.GlassCorners},
     * #144). Starts on the corners the bar has always had. {@link #GLASS_TAB_BAR_LIQUID} is fully round whatever
     * is picked, so the choice rests while that's on. A change shows after a restart, so it asks for one.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.misc.GlassCorners> GLASS_TAB_BAR_CORNERS =
            new EnumSetting<>("hushgram_glass_tab_bar_corners",
                    app.hushgram.extension.instagram.misc.GlassCorners.STANDARD, true, new Setting.Availability() {
                        @Override public boolean isAvailable() {
                            return GLASS_TAB_BAR.savedValue() && !GLASS_TAB_BAR_LIQUID.savedValue();
                        }

                        @Override public List<Setting<?>> getParentSettings() {
                            return Collections.singletonList(GLASS_TAB_BAR);
                        }
                    });

    /**
     * Under {@link #GLASS_TAB_BAR_FLOAT}: how much room a floating pill leaves under itself
     * ({@link app.hushgram.extension.instagram.misc.GlassLift}, #87). Starts where the pill has always sat.
     * A change shows after a restart, so it asks for one.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.misc.GlassLift> GLASS_TAB_BAR_LIFT =
            new EnumSetting<>("hushgram_glass_tab_bar_lift",
                    app.hushgram.extension.instagram.misc.GlassLift.STANDARD, true, parent(GLASS_TAB_BAR_FLOAT));

    /**
     * On the Reels screen the tab bar slides away once the screen has gone this long without a touch
     * ({@link app.hushgram.extension.instagram.misc.GlassReelsHide}, #170). The glass pill or, with
     * {@link #GLASS_TAB_BAR} off, Instagram's own bar, whose room the reel takes while it's away (#343), so
     * it isn't under the glass switch. A tap where the bar sits, a tab change or Back brings it back. A drag
     * there is the reel's seek bar's (#221). It has nothing to do with
     * {@link #GLASS_TAB_BAR_HIDE_ON_SCROLL}, which leaves the bar alone on every reel. Starts on never. Read
     * as the bar is built, so a change asks for a restart.
     */
    public static final EnumSetting<app.hushgram.extension.instagram.misc.GlassReelsHide> GLASS_TAB_BAR_REELS_HIDE =
            new EnumSetting<>("hushgram_glass_tab_bar_reels_hide",
                    app.hushgram.extension.instagram.misc.GlassReelsHide.NEVER, true);
}
