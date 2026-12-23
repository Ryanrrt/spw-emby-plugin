package io.github.ryanrrt.spw.emby.i18n;

import io.github.ryanrrt.spw.emby.model.EmbyModels;
import java.util.Locale;

/**
 * 三语本地化资源中心：
 * - ZH_CN：简体中文
 * - ZH_TW：台灣繁體中文（獨立在地化撰寫，使用台灣慣用語與全形標點）
 * - EN：English
 */
public final class I18n {
    private I18n() {}

    public static Strings current() {
        return of(HostLocale.current());
    }

    public static Strings of(AppLang lang) {
        if (lang == null) return ZH_CN;
        return switch (lang) {
            case ZH_CN -> ZH_CN;
            case ZH_TW -> ZH_TW;
            case EN -> EN;
        };
    }

    /** 将字节数格式化为易读字符串（KB / MB / GB）。 */
    public static String formatBytes(long bytes) {
        long safe = Math.max(0L, bytes);
        if (safe < 1024L) return safe + " B";
        if (safe < 1024L * 1024L) return String.format(Locale.ROOT, "%.1f KB", safe / 1024.0);
        if (safe < 1024L * 1024L * 1024L)
            return String.format(Locale.ROOT, "%.1f MB", safe / (1024.0 * 1024.0));
        return String.format(Locale.ROOT, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0));
    }

    public static final class Strings {
        // Plugin & Host
        public final String permissionHelpToast;
        public final String hostThemeUnavailable;
        public final String sidebarUnavailableNotice;

        // EmbyClient errors
        public final String errCredentialsIncomplete;
        public final String errInvalidServerAddress;
        public final String errConnectionClosedReconnect;
        public final String errConnectionClosed;
        public final String errInvalidJsonResponse;
        public final String errEnterUsername;
        public final String errAuthMissingToken;
        public final String errSavedSessionExpired;
        public final String errNotLoggedIn;
        public final String errCoverUnavailable;
        public final String errPlaylistNameEmpty;
        public final String errCreatePlaylistNoId;
        public final String errResponseTooLarge;
        public final String errHttpAuthFmt;
        public final String errHttpGenericFmt;
        public final String errTlsFailed;
        public final String errTimeout;
        public final String errConnectionInterrupted;

        // LoopbackServer errors
        public final String errLoopbackUnavailable;
        public final String errAudioInvalidPartial;
        public final String errAudioRangeMismatch;
        public final String errAudioErrorDocument;
        public final String errAudioXmlJsonRejected;
        public final String errAudioReadInterrupted;

        // Models
        public final String sortName;
        public final String sortDateAdded;
        public final String sortYear;
        public final String sortRandom;
        public final String allLibraries;
        public final String unnamedLibrary;
        public final String embyPlaylistLabel;
        public final String artistAlbumCountFmt;
        public final String artistLabel;

        // AppSession
        public final String compatChecking;
        public final String compatAllReady;
        public final String compatPlaybackOnly;
        public final String compatUnavailableFmt;
        public final String noticeReportingFailed;
        public final String noticeMetadataFailed;
        public final String errConnectFirst;
        public final String errBridgeUnavailable;
        public final String errSyncFailedFmt;
        public final String errClearFailedFmt;
        public final String errPushFailedFmt;
        public final String noticeCacheClearFailed;
        public final String statusSubmittingQueue;
        public final String statusQueueSubmittedFmt;
        public final String errPlayFailedFmt;
        public final String noticeCacheCleared;
        public final String errGenericOperationFmt;

        // Sync Engine & Watcher
        public final String syncSummaryBaseFmt;
        public final String syncSummaryRemovedFmt;
        public final String syncProgressFetchingSongs;
        public final String syncProgressFetchingSongsCountFmt;
        public final String syncProgressSyncingTracksFmt;
        public final String syncProgressRebuildingIndex;
        public final String syncProgressSyncingArtists;
        public final String syncProgressSyncingPlaylists;
        public final String favoritesPlaylistTitle;
        public final String favoritesPlaylistDesc;
        public final String recentPlaylistTitle;
        public final String recentPlaylistDesc;
        public final String syncProgressClearing;
        public final String syncProgressClearedFmt;
        public final String noticeAutoPushedPlaylistFmt;
        public final String playlistAlreadyLinkedFmt;
        public final String playlistPushedFmt;
        public final String errPlaylistNotFound;
        public final String errPlaylistNoEmbySongs;

        // UI Status & Credential Hints
        public final String statusWelcome;
        public final String statusConnectedFmt;
        public final String statusConnecting;
        public final String statusLoading;
        public final String statusLoggedOut;
        public final String statusCredRestoreFailed;
        public final String statusEnterSearchTerm;
        public final String statusSelectSongFirst;
        public final String statusLoadedFavoritesFmt;
        public final String statusNoFavorites;
        public final String statusLoadedItemsFmt;
        public final String statusItemTrackCountFmt;
        public final String statusLoadedSongsFmt;
        public final String statusProcessingPrefix;

        public final String credentialDefaultHint;
        public final String credentialRestoreFailed;
        public final String credentialSaving;
        public final String credentialRestored;
        public final String credentialSaved;
        public final String credentialSaveFailed;
        public final String credentialForgetting;
        public final String credentialForgotten;
        public final String credentialDeleteFailed;

        public final String syncDefaultHint;
        public final String syncConfigSaveFailed;
        public final String syncBridgeUnavailableBrowseHint;
        public final String syncStartingAuto;
        public final String syncStartingScheduled;
        public final String syncStartingManual;
        public final String syncClearedNotice;
        public final String syncConnectedNoBridge;
        public final String syncPushingPlaylist;

        // Quick Browse & Navigation
        public final String selectAlbumHint;
        public final String selectPlaylistHint;
        public final String selectArtistHint;
        public final String searchTitleFmt;
        public final String searchPlaceholder;
        public final String btnSearch;
        public final String tabAlbums;
        public final String tabPlaylists;
        public final String tabArtists;
        public final String tabFavorites;
        public final String tabSearchResults;
        public final String labelLibrary;
        public final String labelSort;

        // Account Card
        public final String accountCardTitle;
        public final String badgeDpapi;
        public final String fieldServerAddress;
        public final String fieldUsername;
        public final String placeholderUsername;
        public final String fieldPassword;
        public final String placeholderPasswordReconnect;
        public final String placeholderPasswordInitial;
        public final String checkboxAllowHttp;
        public final String btnLogoutForget;
        public final String btnConnecting;
        public final String btnConnectSave;
        public final String confirmForgetPrompt;
        public final String btnCancel;
        public final String btnConfirmForget;

        // Collections & Songs Panels
        public final String headerAlbums;
        public final String headerPlaylists;
        public final String headerArtists;
        public final String badgeItemsCountFmt;
        public final String badgeTracksCountFmt;
        public final String emptyListLoading;
        public final String emptyListNotConnected;
        public final String emptyListNone;
        public final String emptyListLoadingDesc;
        public final String emptyListNotConnectedDesc;
        public final String emptyListNoneDesc;
        public final String unknownValue;
        public final String unknownArtist;
        public final String unknownAlbum;
        public final String btnLoadMore;
        public final String btnLoadMoreSongs;
        public final String songPanelEmptyHint;
        public final String songPanelCountHintFmt;
        public final String btnPlayAll;
        public final String btnPlaySelected;
        public final String colTitle;
        public final String colArtist;
        public final String colAlbum;
        public final String colDuration;
        public final String emptySongsLoading;
        public final String emptySongsWaiting;
        public final String emptySongsNoMatch;
        public final String emptySongsNoFavs;
        public final String emptySongsListEmpty;
        public final String emptySongsNoneSelected;
        public final String emptySongsLoadingDesc;
        public final String emptySongsWaitingDesc;
        public final String emptySongsNoMatchDesc;
        public final String emptySongsNoFavsDesc;
        public final String emptySongsListEmptyDesc;
        public final String emptySongsNoneSelectedDesc;

        // Sync Console
        public final String syncNever;
        public final String syncConsoleTitle;
        public final String syncConsoleSubtitle;
        public final String badgeBridgeReady;
        public final String badgeQuickBrowseOnly;
        public final String metricSyncedTracks;
        public final String metricSyncedArtists;
        public final String metricSyncedPlaylists;
        public final String metricLastSync;
        public final String metricTracksShort;
        public final String metricArtistsShort;
        public final String metricPlaylistsShort;
        public final String metricTracksValueFmt;
        public final String metricArtistsValueFmt;
        public final String metricPlaylistsValueFmt;
        public final String labelLastSyncCompactFmt;
        public final String btnSyncing;
        public final String btnSyncNow;
        public final String btnClearImported;
        public final String confirmClearPrompt;
        public final String btnConfirmClear;
        public final String cacheUsageSummaryFmt;
        public final String btnOpenDataDir;
        public final String noticeOpenDataDirFailedFmt;
        public final String btnRefreshEmbyLibrary;
        public final String btnRefreshingEmbyLibrary;
        public final String noticeEmbyLibraryRefreshTriggered;
        public final String errAdminRequired;
        public final String errRefreshLibraryFailedFmt;

        // Sync Options
        public final String optionsCardTitle;
        public final String optionsSelectLibrariesHint;
        public final String optAutoSyncTitle;
        public final String optAutoSyncDesc;
        public final String optScheduledSyncTitle;
        public final String optScheduledSyncDesc;
        public final String intervalOff;
        public final String interval30m;
        public final String interval60m;
        public final String optArtistCoversTitle;
        public final String optArtistCoversDesc;
        public final String optFavPlaylistTitle;
        public final String optFavPlaylistDesc;
        public final String optRecentPlaylistTitle;
        public final String optRecentPlaylistDesc;
        public final String optEmbyLyricsTitle;
        public final String optEmbyLyricsDesc;
        public final String optAdminActionsTitle;
        public final String optAdminActionsDesc;
        public final String optAdminActionsNotAdminDesc;
        public final String optBiSyncTitle;
        public final String optBiSyncDesc;
        public final String optAutoPushTitle;
        public final String optAutoPushDesc;

        // Push Playlists Card
        public final String pushCardTitle;
        public final String pushCardDesc;
        public final String btnRefreshPlaylists;
        public final String pushBridgeUnavailable;
        public final String pushEmptyHint;
        public final String pushTrackCountFmt;
        public final String btnPushing;
        public final String btnPushToEmby;

        // Header & Status Bar
        public final String statusBarTip;
        public final String badgeRestoring;
        public final String badgeConnected;
        public final String badgeDisconnected;
        public final String btnSyncConsole;
        public final String btnQuickBrowse;
        public final String btnRefresh;
        public final String btnClearCache;
        public final String btnCollapseAccount;
        public final String btnManageAccount;

        private Strings(Builder b) {
            this.permissionHelpToast = b.permissionHelpToast;
            this.hostThemeUnavailable = b.hostThemeUnavailable;
            this.sidebarUnavailableNotice = b.sidebarUnavailableNotice;
            this.errCredentialsIncomplete = b.errCredentialsIncomplete;
            this.errInvalidServerAddress = b.errInvalidServerAddress;
            this.errConnectionClosedReconnect = b.errConnectionClosedReconnect;
            this.errConnectionClosed = b.errConnectionClosed;
            this.errInvalidJsonResponse = b.errInvalidJsonResponse;
            this.errEnterUsername = b.errEnterUsername;
            this.errAuthMissingToken = b.errAuthMissingToken;
            this.errSavedSessionExpired = b.errSavedSessionExpired;
            this.errNotLoggedIn = b.errNotLoggedIn;
            this.errCoverUnavailable = b.errCoverUnavailable;
            this.errPlaylistNameEmpty = b.errPlaylistNameEmpty;
            this.errCreatePlaylistNoId = b.errCreatePlaylistNoId;
            this.errResponseTooLarge = b.errResponseTooLarge;
            this.errHttpAuthFmt = b.errHttpAuthFmt;
            this.errHttpGenericFmt = b.errHttpGenericFmt;
            this.errTlsFailed = b.errTlsFailed;
            this.errTimeout = b.errTimeout;
            this.errConnectionInterrupted = b.errConnectionInterrupted;
            this.errLoopbackUnavailable = b.errLoopbackUnavailable;
            this.errAudioInvalidPartial = b.errAudioInvalidPartial;
            this.errAudioRangeMismatch = b.errAudioRangeMismatch;
            this.errAudioErrorDocument = b.errAudioErrorDocument;
            this.errAudioXmlJsonRejected = b.errAudioXmlJsonRejected;
            this.errAudioReadInterrupted = b.errAudioReadInterrupted;
            this.sortName = b.sortName;
            this.sortDateAdded = b.sortDateAdded;
            this.sortYear = b.sortYear;
            this.sortRandom = b.sortRandom;
            this.allLibraries = b.allLibraries;
            this.unnamedLibrary = b.unnamedLibrary;
            this.embyPlaylistLabel = b.embyPlaylistLabel;
            this.artistAlbumCountFmt = b.artistAlbumCountFmt;
            this.artistLabel = b.artistLabel;
            this.compatChecking = b.compatChecking;
            this.compatAllReady = b.compatAllReady;
            this.compatPlaybackOnly = b.compatPlaybackOnly;
            this.compatUnavailableFmt = b.compatUnavailableFmt;
            this.noticeReportingFailed = b.noticeReportingFailed;
            this.noticeMetadataFailed = b.noticeMetadataFailed;
            this.errConnectFirst = b.errConnectFirst;
            this.errBridgeUnavailable = b.errBridgeUnavailable;
            this.errSyncFailedFmt = b.errSyncFailedFmt;
            this.errClearFailedFmt = b.errClearFailedFmt;
            this.errPushFailedFmt = b.errPushFailedFmt;
            this.noticeCacheClearFailed = b.noticeCacheClearFailed;
            this.statusSubmittingQueue = b.statusSubmittingQueue;
            this.statusQueueSubmittedFmt = b.statusQueueSubmittedFmt;
            this.errPlayFailedFmt = b.errPlayFailedFmt;
            this.noticeCacheCleared = b.noticeCacheCleared;
            this.errGenericOperationFmt = b.errGenericOperationFmt;
            this.syncSummaryBaseFmt = b.syncSummaryBaseFmt;
            this.syncSummaryRemovedFmt = b.syncSummaryRemovedFmt;
            this.syncProgressFetchingSongs = b.syncProgressFetchingSongs;
            this.syncProgressFetchingSongsCountFmt = b.syncProgressFetchingSongsCountFmt;
            this.syncProgressSyncingTracksFmt = b.syncProgressSyncingTracksFmt;
            this.syncProgressRebuildingIndex = b.syncProgressRebuildingIndex;
            this.syncProgressSyncingArtists = b.syncProgressSyncingArtists;
            this.syncProgressSyncingPlaylists = b.syncProgressSyncingPlaylists;
            this.favoritesPlaylistTitle = b.favoritesPlaylistTitle;
            this.favoritesPlaylistDesc = b.favoritesPlaylistDesc;
            this.recentPlaylistTitle = b.recentPlaylistTitle;
            this.recentPlaylistDesc = b.recentPlaylistDesc;
            this.syncProgressClearing = b.syncProgressClearing;
            this.syncProgressClearedFmt = b.syncProgressClearedFmt;
            this.noticeAutoPushedPlaylistFmt = b.noticeAutoPushedPlaylistFmt;
            this.playlistAlreadyLinkedFmt = b.playlistAlreadyLinkedFmt;
            this.playlistPushedFmt = b.playlistPushedFmt;
            this.errPlaylistNotFound = b.errPlaylistNotFound;
            this.errPlaylistNoEmbySongs = b.errPlaylistNoEmbySongs;
            this.statusWelcome = b.statusWelcome;
            this.statusConnectedFmt = b.statusConnectedFmt;
            this.statusConnecting = b.statusConnecting;
            this.statusLoading = b.statusLoading;
            this.statusLoggedOut = b.statusLoggedOut;
            this.statusCredRestoreFailed = b.statusCredRestoreFailed;
            this.statusEnterSearchTerm = b.statusEnterSearchTerm;
            this.statusSelectSongFirst = b.statusSelectSongFirst;
            this.statusLoadedFavoritesFmt = b.statusLoadedFavoritesFmt;
            this.statusNoFavorites = b.statusNoFavorites;
            this.statusLoadedItemsFmt = b.statusLoadedItemsFmt;
            this.statusItemTrackCountFmt = b.statusItemTrackCountFmt;
            this.statusLoadedSongsFmt = b.statusLoadedSongsFmt;
            this.statusProcessingPrefix = b.statusProcessingPrefix;
            this.credentialDefaultHint = b.credentialDefaultHint;
            this.credentialRestoreFailed = b.credentialRestoreFailed;
            this.credentialSaving = b.credentialSaving;
            this.credentialRestored = b.credentialRestored;
            this.credentialSaved = b.credentialSaved;
            this.credentialSaveFailed = b.credentialSaveFailed;
            this.credentialForgetting = b.credentialForgetting;
            this.credentialForgotten = b.credentialForgotten;
            this.credentialDeleteFailed = b.credentialDeleteFailed;
            this.syncDefaultHint = b.syncDefaultHint;
            this.syncConfigSaveFailed = b.syncConfigSaveFailed;
            this.syncBridgeUnavailableBrowseHint = b.syncBridgeUnavailableBrowseHint;
            this.syncStartingAuto = b.syncStartingAuto;
            this.syncStartingScheduled = b.syncStartingScheduled;
            this.syncStartingManual = b.syncStartingManual;
            this.syncClearedNotice = b.syncClearedNotice;
            this.syncConnectedNoBridge = b.syncConnectedNoBridge;
            this.syncPushingPlaylist = b.syncPushingPlaylist;
            this.selectAlbumHint = b.selectAlbumHint;
            this.selectPlaylistHint = b.selectPlaylistHint;
            this.selectArtistHint = b.selectArtistHint;
            this.searchTitleFmt = b.searchTitleFmt;
            this.searchPlaceholder = b.searchPlaceholder;
            this.btnSearch = b.btnSearch;
            this.tabAlbums = b.tabAlbums;
            this.tabPlaylists = b.tabPlaylists;
            this.tabArtists = b.tabArtists;
            this.tabFavorites = b.tabFavorites;
            this.tabSearchResults = b.tabSearchResults;
            this.labelLibrary = b.labelLibrary;
            this.labelSort = b.labelSort;
            this.accountCardTitle = b.accountCardTitle;
            this.badgeDpapi = b.badgeDpapi;
            this.fieldServerAddress = b.fieldServerAddress;
            this.fieldUsername = b.fieldUsername;
            this.placeholderUsername = b.placeholderUsername;
            this.fieldPassword = b.fieldPassword;
            this.placeholderPasswordReconnect = b.placeholderPasswordReconnect;
            this.placeholderPasswordInitial = b.placeholderPasswordInitial;
            this.checkboxAllowHttp = b.checkboxAllowHttp;
            this.btnLogoutForget = b.btnLogoutForget;
            this.btnConnecting = b.btnConnecting;
            this.btnConnectSave = b.btnConnectSave;
            this.confirmForgetPrompt = b.confirmForgetPrompt;
            this.btnCancel = b.btnCancel;
            this.btnConfirmForget = b.btnConfirmForget;
            this.headerAlbums = b.headerAlbums;
            this.headerPlaylists = b.headerPlaylists;
            this.headerArtists = b.headerArtists;
            this.badgeItemsCountFmt = b.badgeItemsCountFmt;
            this.badgeTracksCountFmt = b.badgeTracksCountFmt;
            this.emptyListLoading = b.emptyListLoading;
            this.emptyListNotConnected = b.emptyListNotConnected;
            this.emptyListNone = b.emptyListNone;
            this.emptyListLoadingDesc = b.emptyListLoadingDesc;
            this.emptyListNotConnectedDesc = b.emptyListNotConnectedDesc;
            this.emptyListNoneDesc = b.emptyListNoneDesc;
            this.unknownValue = b.unknownValue;
            this.unknownArtist = b.unknownArtist;
            this.unknownAlbum = b.unknownAlbum;
            this.btnLoadMore = b.btnLoadMore;
            this.btnLoadMoreSongs = b.btnLoadMoreSongs;
            this.songPanelEmptyHint = b.songPanelEmptyHint;
            this.songPanelCountHintFmt = b.songPanelCountHintFmt;
            this.btnPlayAll = b.btnPlayAll;
            this.btnPlaySelected = b.btnPlaySelected;
            this.colTitle = b.colTitle;
            this.colArtist = b.colArtist;
            this.colAlbum = b.colAlbum;
            this.colDuration = b.colDuration;
            this.emptySongsLoading = b.emptySongsLoading;
            this.emptySongsWaiting = b.emptySongsWaiting;
            this.emptySongsNoMatch = b.emptySongsNoMatch;
            this.emptySongsNoFavs = b.emptySongsNoFavs;
            this.emptySongsListEmpty = b.emptySongsListEmpty;
            this.emptySongsNoneSelected = b.emptySongsNoneSelected;
            this.emptySongsLoadingDesc = b.emptySongsLoadingDesc;
            this.emptySongsWaitingDesc = b.emptySongsWaitingDesc;
            this.emptySongsNoMatchDesc = b.emptySongsNoMatchDesc;
            this.emptySongsNoFavsDesc = b.emptySongsNoFavsDesc;
            this.emptySongsListEmptyDesc = b.emptySongsListEmptyDesc;
            this.emptySongsNoneSelectedDesc = b.emptySongsNoneSelectedDesc;
            this.syncNever = b.syncNever;
            this.syncConsoleTitle = b.syncConsoleTitle;
            this.syncConsoleSubtitle = b.syncConsoleSubtitle;
            this.badgeBridgeReady = b.badgeBridgeReady;
            this.badgeQuickBrowseOnly = b.badgeQuickBrowseOnly;
            this.metricSyncedTracks = b.metricSyncedTracks;
            this.metricSyncedArtists = b.metricSyncedArtists;
            this.metricSyncedPlaylists = b.metricSyncedPlaylists;
            this.metricLastSync = b.metricLastSync;
            this.metricTracksShort = b.metricTracksShort;
            this.metricArtistsShort = b.metricArtistsShort;
            this.metricPlaylistsShort = b.metricPlaylistsShort;
            this.metricTracksValueFmt = b.metricTracksValueFmt;
            this.metricArtistsValueFmt = b.metricArtistsValueFmt;
            this.metricPlaylistsValueFmt = b.metricPlaylistsValueFmt;
            this.labelLastSyncCompactFmt = b.labelLastSyncCompactFmt;
            this.btnSyncing = b.btnSyncing;
            this.btnSyncNow = b.btnSyncNow;
            this.btnClearImported = b.btnClearImported;
            this.confirmClearPrompt = b.confirmClearPrompt;
            this.btnConfirmClear = b.btnConfirmClear;
            this.cacheUsageSummaryFmt = b.cacheUsageSummaryFmt;
            this.btnOpenDataDir = b.btnOpenDataDir;
            this.noticeOpenDataDirFailedFmt = b.noticeOpenDataDirFailedFmt;
            this.btnRefreshEmbyLibrary = b.btnRefreshEmbyLibrary;
            this.btnRefreshingEmbyLibrary = b.btnRefreshingEmbyLibrary;
            this.noticeEmbyLibraryRefreshTriggered = b.noticeEmbyLibraryRefreshTriggered;
            this.errAdminRequired = b.errAdminRequired;
            this.errRefreshLibraryFailedFmt = b.errRefreshLibraryFailedFmt;
            this.optionsCardTitle = b.optionsCardTitle;
            this.optionsSelectLibrariesHint = b.optionsSelectLibrariesHint;
            this.optAutoSyncTitle = b.optAutoSyncTitle;
            this.optAutoSyncDesc = b.optAutoSyncDesc;
            this.optScheduledSyncTitle = b.optScheduledSyncTitle;
            this.optScheduledSyncDesc = b.optScheduledSyncDesc;
            this.intervalOff = b.intervalOff;
            this.interval30m = b.interval30m;
            this.interval60m = b.interval60m;
            this.optArtistCoversTitle = b.optArtistCoversTitle;
            this.optArtistCoversDesc = b.optArtistCoversDesc;
            this.optFavPlaylistTitle = b.optFavPlaylistTitle;
            this.optFavPlaylistDesc = b.optFavPlaylistDesc;
            this.optRecentPlaylistTitle = b.optRecentPlaylistTitle;
            this.optRecentPlaylistDesc = b.optRecentPlaylistDesc;
            this.optEmbyLyricsTitle = b.optEmbyLyricsTitle;
            this.optEmbyLyricsDesc = b.optEmbyLyricsDesc;
            this.optAdminActionsTitle = b.optAdminActionsTitle;
            this.optAdminActionsDesc = b.optAdminActionsDesc;
            this.optAdminActionsNotAdminDesc = b.optAdminActionsNotAdminDesc;
            this.optBiSyncTitle = b.optBiSyncTitle;
            this.optBiSyncDesc = b.optBiSyncDesc;
            this.optAutoPushTitle = b.optAutoPushTitle;
            this.optAutoPushDesc = b.optAutoPushDesc;
            this.pushCardTitle = b.pushCardTitle;
            this.pushCardDesc = b.pushCardDesc;
            this.btnRefreshPlaylists = b.btnRefreshPlaylists;
            this.pushBridgeUnavailable = b.pushBridgeUnavailable;
            this.pushEmptyHint = b.pushEmptyHint;
            this.pushTrackCountFmt = b.pushTrackCountFmt;
            this.btnPushing = b.btnPushing;
            this.btnPushToEmby = b.btnPushToEmby;
            this.statusBarTip = b.statusBarTip;
            this.badgeRestoring = b.badgeRestoring;
            this.badgeConnected = b.badgeConnected;
            this.badgeDisconnected = b.badgeDisconnected;
            this.btnSyncConsole = b.btnSyncConsole;
            this.btnQuickBrowse = b.btnQuickBrowse;
            this.btnRefresh = b.btnRefresh;
            this.btnClearCache = b.btnClearCache;
            this.btnCollapseAccount = b.btnCollapseAccount;
            this.btnManageAccount = b.btnManageAccount;
        }

        public String albumSortLabel(EmbyModels.AlbumSort sort) {
            if (sort == null) return sortName;
            return switch (sort) {
                case NAME -> sortName;
                case DATE_ADDED -> sortDateAdded;
                case YEAR -> sortYear;
                case RANDOM -> sortRandom;
            };
        }

        public String errHttpAuth(int status) {
            return String.format(Locale.ROOT, errHttpAuthFmt, status);
        }

        public String errHttpGeneric(int status) {
            return String.format(Locale.ROOT, errHttpGenericFmt, status);
        }

        public String artistAlbumCount(long count) {
            return String.format(Locale.ROOT, artistAlbumCountFmt, count);
        }

        public String compatUnavailable(String reason) {
            return String.format(Locale.ROOT, compatUnavailableFmt, reason);
        }

        public String errSyncFailed(String reason) {
            return String.format(Locale.ROOT, errSyncFailedFmt, reason);
        }

        public String errClearFailed(String reason) {
            return String.format(Locale.ROOT, errClearFailedFmt, reason);
        }

        public String errPushFailed(String reason) {
            return String.format(Locale.ROOT, errPushFailedFmt, reason);
        }

        public String statusQueueSubmitted(int count) {
            return String.format(Locale.ROOT, statusQueueSubmittedFmt, count);
        }

        public String errPlayFailed(String reason) {
            return String.format(Locale.ROOT, errPlayFailedFmt, reason);
        }

        public String errGenericOperation(String type) {
            return String.format(Locale.ROOT, errGenericOperationFmt, type);
        }

        public String syncSummary(int tracks, int artists, int playlists, int removedTracks) {
            String base = String.format(Locale.ROOT, syncSummaryBaseFmt, tracks, artists, playlists);
            return removedTracks > 0
                    ? base + String.format(Locale.ROOT, syncSummaryRemovedFmt, removedTracks)
                    : base;
        }

        public String syncProgressFetchingSongsCount(int count) {
            return String.format(Locale.ROOT, syncProgressFetchingSongsCountFmt, count);
        }

        public String syncProgressSyncingTracks(int count) {
            return String.format(Locale.ROOT, syncProgressSyncingTracksFmt, count);
        }

        public String syncProgressCleared(int count) {
            return String.format(Locale.ROOT, syncProgressClearedFmt, count);
        }

        public String noticeAutoPushedPlaylist(String title) {
            return String.format(Locale.ROOT, noticeAutoPushedPlaylistFmt, title);
        }

        public String playlistAlreadyLinked(String title) {
            return String.format(Locale.ROOT, playlistAlreadyLinkedFmt, title);
        }

        public String playlistPushed(String title) {
            return String.format(Locale.ROOT, playlistPushedFmt, title);
        }

        public String statusConnected(String summary) {
            return String.format(Locale.ROOT, statusConnectedFmt, summary);
        }

        public String statusLoadedFavorites(int count) {
            return String.format(Locale.ROOT, statusLoadedFavoritesFmt, count);
        }

        public String statusLoadedItems(int count) {
            return String.format(Locale.ROOT, statusLoadedItemsFmt, count);
        }

        public String statusItemTrackCount(String name, int count) {
            return String.format(Locale.ROOT, statusItemTrackCountFmt, name, count);
        }

        public String statusLoadedSongs(int count) {
            return String.format(Locale.ROOT, statusLoadedSongsFmt, count);
        }

        public String searchTitle(String term) {
            return String.format(Locale.ROOT, searchTitleFmt, term);
        }

        public String badgeItemsCount(int count) {
            return String.format(Locale.ROOT, badgeItemsCountFmt, count);
        }

        public String badgeTracksCount(long count) {
            return String.format(Locale.ROOT, badgeTracksCountFmt, count);
        }

        public String songPanelCountHint(int count) {
            return String.format(Locale.ROOT, songPanelCountHintFmt, count);
        }

        public String metricTracksValue(int count) {
            return String.format(Locale.ROOT, metricTracksValueFmt, count);
        }

        public String metricArtistsValue(int count) {
            return String.format(Locale.ROOT, metricArtistsValueFmt, count);
        }

        public String metricPlaylistsValue(int count) {
            return String.format(Locale.ROOT, metricPlaylistsValueFmt, count);
        }

        public String labelLastSyncCompact(String timeText) {
            return String.format(Locale.ROOT, labelLastSyncCompactFmt, timeText);
        }

        public String cacheUsageSummary(
                long audioUsed, long audioCap, long artUsed, long artCap) {
            return String.format(
                    Locale.ROOT,
                    cacheUsageSummaryFmt,
                    formatBytes(audioUsed),
                    formatBytes(audioCap),
                    formatBytes(artUsed),
                    formatBytes(artCap));
        }

        public String pushTrackCount(int count) {
            return String.format(Locale.ROOT, pushTrackCountFmt, count);
        }

        public String noticeOpenDataDirFailed(String reason) {
            return String.format(Locale.ROOT, noticeOpenDataDirFailedFmt, reason);
        }

        public String errRefreshLibraryFailed(String reason) {
            return String.format(Locale.ROOT, errRefreshLibraryFailedFmt, reason);
        }

        private static final class Builder {
            String permissionHelpToast, hostThemeUnavailable, sidebarUnavailableNotice;
            String errCredentialsIncomplete, errInvalidServerAddress, errConnectionClosedReconnect;
            String errConnectionClosed, errInvalidJsonResponse, errEnterUsername;
            String errAuthMissingToken, errSavedSessionExpired, errNotLoggedIn;
            String errCoverUnavailable, errPlaylistNameEmpty, errCreatePlaylistNoId;
            String errResponseTooLarge, errHttpAuthFmt, errHttpGenericFmt;
            String errTlsFailed, errTimeout, errConnectionInterrupted;
            String errLoopbackUnavailable, errAudioInvalidPartial, errAudioRangeMismatch;
            String errAudioErrorDocument, errAudioXmlJsonRejected, errAudioReadInterrupted;
            String sortName, sortDateAdded, sortYear, sortRandom;
            String allLibraries, unnamedLibrary, embyPlaylistLabel, artistAlbumCountFmt, artistLabel;
            String compatChecking, compatAllReady, compatPlaybackOnly, compatUnavailableFmt;
            String noticeReportingFailed, noticeMetadataFailed, errConnectFirst, errBridgeUnavailable;
            String errSyncFailedFmt, errClearFailedFmt, errPushFailedFmt, noticeCacheClearFailed;
            String statusSubmittingQueue, statusQueueSubmittedFmt, errPlayFailedFmt;
            String noticeCacheCleared, errGenericOperationFmt;
            String syncSummaryBaseFmt, syncSummaryRemovedFmt, syncProgressFetchingSongs;
            String syncProgressFetchingSongsCountFmt, syncProgressSyncingTracksFmt;
            String syncProgressRebuildingIndex, syncProgressSyncingArtists, syncProgressSyncingPlaylists;
            String favoritesPlaylistTitle, favoritesPlaylistDesc, recentPlaylistTitle, recentPlaylistDesc;
            String syncProgressClearing, syncProgressClearedFmt;
            String noticeAutoPushedPlaylistFmt, playlistAlreadyLinkedFmt, playlistPushedFmt;
            String errPlaylistNotFound, errPlaylistNoEmbySongs;
            String statusWelcome, statusConnectedFmt, statusConnecting, statusLoading, statusLoggedOut;
            String statusCredRestoreFailed, statusEnterSearchTerm, statusSelectSongFirst;
            String statusLoadedFavoritesFmt, statusNoFavorites, statusLoadedItemsFmt;
            String statusItemTrackCountFmt, statusLoadedSongsFmt, statusProcessingPrefix;
            String credentialDefaultHint, credentialRestoreFailed, credentialSaving;
            String credentialRestored, credentialSaved, credentialSaveFailed;
            String credentialForgetting, credentialForgotten, credentialDeleteFailed;
            String syncDefaultHint, syncConfigSaveFailed, syncBridgeUnavailableBrowseHint;
            String syncStartingAuto, syncStartingScheduled, syncStartingManual;
            String syncClearedNotice, syncConnectedNoBridge, syncPushingPlaylist;
            String selectAlbumHint, selectPlaylistHint, selectArtistHint, searchTitleFmt;
            String searchPlaceholder, btnSearch, tabAlbums, tabPlaylists, tabArtists;
            String tabFavorites, tabSearchResults, labelLibrary, labelSort;
            String accountCardTitle, badgeDpapi, fieldServerAddress, fieldUsername;
            String placeholderUsername, fieldPassword, placeholderPasswordReconnect;
            String placeholderPasswordInitial, checkboxAllowHttp, btnLogoutForget;
            String btnConnecting, btnConnectSave, confirmForgetPrompt, btnCancel, btnConfirmForget;
            String headerAlbums, headerPlaylists, headerArtists, badgeItemsCountFmt, badgeTracksCountFmt;
            String emptyListLoading, emptyListNotConnected, emptyListNone;
            String emptyListLoadingDesc, emptyListNotConnectedDesc, emptyListNoneDesc;
            String unknownValue, unknownArtist, unknownAlbum, btnLoadMore, btnLoadMoreSongs;
            String songPanelEmptyHint, songPanelCountHintFmt, btnPlayAll, btnPlaySelected;
            String colTitle, colArtist, colAlbum, colDuration;
            String emptySongsLoading, emptySongsWaiting, emptySongsNoMatch, emptySongsNoFavs;
            String emptySongsListEmpty, emptySongsNoneSelected;
            String emptySongsLoadingDesc, emptySongsWaitingDesc, emptySongsNoMatchDesc;
            String emptySongsNoFavsDesc, emptySongsListEmptyDesc, emptySongsNoneSelectedDesc;
            String syncNever, syncConsoleTitle, syncConsoleSubtitle;
            String badgeBridgeReady, badgeQuickBrowseOnly;
            String metricSyncedTracks, metricSyncedArtists, metricSyncedPlaylists, metricLastSync;
            String metricTracksShort, metricArtistsShort, metricPlaylistsShort;
            String metricTracksValueFmt, metricArtistsValueFmt, metricPlaylistsValueFmt;
            String labelLastSyncCompactFmt, btnSyncing, btnSyncNow, btnClearImported;
            String confirmClearPrompt, btnConfirmClear, cacheUsageSummaryFmt;
            String btnOpenDataDir, noticeOpenDataDirFailedFmt;
            String btnRefreshEmbyLibrary, btnRefreshingEmbyLibrary;
            String noticeEmbyLibraryRefreshTriggered, errAdminRequired, errRefreshLibraryFailedFmt;
            String optionsCardTitle, optionsSelectLibrariesHint;
            String optAutoSyncTitle, optAutoSyncDesc;
            String optScheduledSyncTitle, optScheduledSyncDesc;
            String intervalOff, interval30m, interval60m;
            String optArtistCoversTitle, optArtistCoversDesc;
            String optFavPlaylistTitle, optFavPlaylistDesc;
            String optRecentPlaylistTitle, optRecentPlaylistDesc;
            String optEmbyLyricsTitle, optEmbyLyricsDesc;
            String optAdminActionsTitle, optAdminActionsDesc, optAdminActionsNotAdminDesc;
            String optBiSyncTitle, optBiSyncDesc;
            String optAutoPushTitle, optAutoPushDesc;
            String pushCardTitle, pushCardDesc, btnRefreshPlaylists;
            String pushBridgeUnavailable, pushEmptyHint, pushTrackCountFmt, btnPushing, btnPushToEmby;
            String statusBarTip, badgeRestoring, badgeConnected, badgeDisconnected;
            String btnSyncConsole, btnQuickBrowse, btnRefresh, btnClearCache;
            String btnCollapseAccount, btnManageAccount;

            Strings build() {
                return new Strings(this);
            }
        }
    }

    private static final Strings ZH_CN = buildZhCn();
    private static final Strings ZH_TW = buildZhTw();
    private static final Strings EN = buildEn();

    private static Strings buildZhCn() {
        var b = new Strings.Builder();
        b.permissionHelpToast =
                "Emby 页面需要“允许修改应用行为与界面”权限。请停用后重新启用并勾选；已授权仍无页面时，请检查宿主适配错误并反馈 SPW 版本。";
        b.hostThemeUnavailable = "当前宿主主题不可用，无法显示 Emby 页面。请重启插件或检查宿主兼容性。";
        b.sidebarUnavailableNotice = "主菜单入口不可用，仍可通过模组配置使用 Emby。";

        b.errCredentialsIncomplete = "登录凭据不完整，请重新登录";
        b.errInvalidServerAddress =
                "服务器地址无效；请输入 HTTPS 地址（如 https://emby.example.com），局域网 HTTP 需勾选允许，且不要包含账号、查询参数或片段";
        b.errConnectionClosedReconnect = "连接已关闭，请重新连接";
        b.errConnectionClosed = "连接已关闭";
        b.errInvalidJsonResponse = "协议错误：服务器没有返回合法的 Emby JSON，请核对地址或反代路径";
        b.errEnterUsername = "请输入 Emby 用户名";
        b.errAuthMissingToken = "认证响应缺少令牌或用户 ID，请核对 Emby 服务器地址";
        b.errSavedSessionExpired = "已保存的 Emby 会话已失效，请重新登录";
        b.errNotLoggedIn = "尚未登录 Emby 账号";
        b.errCoverUnavailable = "封面不可用";
        b.errPlaylistNameEmpty = "歌单名称不能为空";
        b.errCreatePlaylistNoId = "Emby 创建歌单未返回 ID";
        b.errResponseTooLarge = "服务器响应过大";
        b.errHttpAuthFmt = "认证失败或会话已过期，请检查用户名/密码或重新登录（HTTP %d）";
        b.errHttpGenericFmt = "服务器返回 HTTP %d，请核对 Emby 地址、资源和服务器状态";
        b.errTlsFailed = "TLS 校验失败：请检查服务器证书和系统时间";
        b.errTimeout = "连接或读取超时，请检查网络后重试";
        b.errConnectionInterrupted = "无法连接或读取中断，请检查 Emby 服务器地址及网络后重试";

        b.errLoopbackUnavailable = "本机流服务不可用，请重新连接";
        b.errAudioInvalidPartial = "音频协议错误：无效的部分响应";
        b.errAudioRangeMismatch = "音频协议错误：响应区间与请求不一致";
        b.errAudioErrorDocument = "音频端点返回错误文档，请检查权限或歌曲是否存在";
        b.errAudioXmlJsonRejected = "音频端点返回 XML/JSON 错误，已拒绝送入播放器";
        b.errAudioReadInterrupted = "音频读取中断；请检查网络后重新点击播放";

        b.sortName = "名称";
        b.sortDateAdded = "最近添加";
        b.sortYear = "发行年份";
        b.sortRandom = "随机发现";
        b.allLibraries = "全部音乐库";
        b.unnamedLibrary = "未命名媒体库";
        b.embyPlaylistLabel = "Emby 歌单";
        b.artistAlbumCountFmt = "%d 张专辑";
        b.artistLabel = "艺术家";

        b.compatChecking = "正在检查宿主兼容性";
        b.compatAllReady = "SPW 原生播放与曲库同步能力检查通过";
        b.compatPlaybackOnly = "SPW 原生播放能力检查通过（原生曲库桥接不可用）";
        b.compatUnavailableFmt = "原生播放不可用：%s";
        b.noticeReportingFailed = "Emby 播放状态上报失败，音频播放不受影响";
        b.noticeMetadataFailed = "原生封面或歌词接入失败，音频播放不受影响";
        b.errConnectFirst = "请先连接 Emby 服务器";
        b.errBridgeUnavailable = "当前 SPW 版本的原生曲库桥接不可用";
        b.errSyncFailedFmt = "同步失败：%s";
        b.errClearFailedFmt = "清理失败：%s";
        b.errPushFailedFmt = "推送失败：%s";
        b.noticeCacheClearFailed = "缓存清理失败，请检查磁盘权限";
        b.statusSubmittingQueue = "正在提交原生播放队列…";
        b.statusQueueSubmittedFmt = "已提交 SPW 原生队列（%d 首）；请在原生播放栏控制播放";
        b.errPlayFailedFmt = "播放失败：%s";
        b.noticeCacheCleared = "音频与封面缓存已清理";
        b.errGenericOperationFmt = "操作失败（%s），请检查宿主版本或重试";

        b.syncSummaryBaseFmt = "同步完成：%d 首歌曲、%d 位艺术家、%d 个歌单";
        b.syncSummaryRemovedFmt = "（清理 %d 首已删除曲目）";
        b.syncProgressFetchingSongs = "正在拉取 Emby 歌曲列表…";
        b.syncProgressFetchingSongsCountFmt = "正在拉取 Emby 歌曲… 已获取 %d 首";
        b.syncProgressSyncingTracksFmt = "正在同步 %d 首歌曲到 SPW 原生曲库…";
        b.syncProgressRebuildingIndex = "正在重建 SPW 专辑与艺术家索引…";
        b.syncProgressSyncingArtists = "正在同步艺术家头图与红心状态…";
        b.syncProgressSyncingPlaylists = "正在同步 Emby 歌单…";
        b.favoritesPlaylistTitle = "Emby 收藏";
        b.favoritesPlaylistDesc = "与 Emby 红心（收藏）歌曲自动双向同步";
        b.recentPlaylistTitle = "Emby 最近新增";
        b.recentPlaylistDesc = "自动同步 Emby 最近新增的 50 首歌曲（只读智能歌单）";
        b.syncProgressClearing = "正在清理已导入的 Emby 曲库…";
        b.syncProgressClearedFmt = "已清除 SPW 中全部导入的 Emby 曲目（%d 首）与同步歌单。";
        b.noticeAutoPushedPlaylistFmt = "已将新建歌单「%s」同步到 Emby";
        b.playlistAlreadyLinkedFmt = "歌单「%s」已与 Emby 关联";
        b.playlistPushedFmt = "已将歌单「%s」同步到 Emby";
        b.errPlaylistNotFound = "未找到指定的 SPW 歌单";
        b.errPlaylistNoEmbySongs = "歌单中不包含 Emby 歌曲，无法推送";

        b.statusWelcome = "请输入 Emby 服务器地址和账号，登录后将使用 Windows 加密保存会话。";
        b.statusConnectedFmt = "已连接：%s";
        b.statusConnecting = "正在连接 Emby 服务器…";
        b.statusLoading = "正在加载…";
        b.statusLoggedOut = "已退出，请重新连接 Emby 服务器。";
        b.statusCredRestoreFailed = "无法恢复加密凭据，请重新登录 Emby。";
        b.statusEnterSearchTerm = "请输入搜索词";
        b.statusSelectSongFirst = "请先选择歌曲";
        b.statusLoadedFavoritesFmt = "已加载 %d 首收藏歌曲。";
        b.statusNoFavorites = "当前音乐库暂无收藏歌曲。";
        b.statusLoadedItemsFmt = "已加载 %d 项；选择条目查看歌曲。";
        b.statusItemTrackCountFmt = "%s · %d 首";
        b.statusLoadedSongsFmt = "已加载 %d 首歌曲";
        b.statusProcessingPrefix = "正在处理 · ";

        b.credentialDefaultHint = "仅保存 Windows DPAPI 加密会话令牌，不保存明文密码。";
        b.credentialRestoreFailed = "加密凭据恢复失败，请重新输入账号密码。";
        b.credentialSaving = "正在加密保存 Emby 会话令牌…";
        b.credentialRestored = "已恢复此设备保存的 Emby 会话。";
        b.credentialSaved = "Emby 会话令牌已使用 Windows 加密保存。";
        b.credentialSaveFailed = "加密凭据保存失败；旧凭据仍保留。";
        b.credentialForgetting = "正在忘记此设备的 Emby 会话…";
        b.credentialForgotten = "已忘记此设备的 Emby 会话凭据。";
        b.credentialDeleteFailed = "凭据删除失败，请检查磁盘权限。";

        b.syncDefaultHint = "连接 Emby 后可将曲库、艺术家头图与歌单直接同步到 SPW 原生曲库。";
        b.syncConfigSaveFailed = "同步配置保存失败，请检查磁盘权限。";
        b.syncBridgeUnavailableBrowseHint = "当前 SPW 版本的原生曲库桥接不可用，仍可使用「在线快览」播放。";
        b.syncStartingAuto = "启动自动同步中…";
        b.syncStartingScheduled = "后台定时增量同步中…";
        b.syncStartingManual = "正在开始 Emby → SPW 原生曲库同步…";
        b.syncClearedNotice = "已清除所有从 Emby 导入的曲目与同步歌单（本地文件未受影响）。";
        b.syncConnectedNoBridge = "已连接 Emby；当前环境未启用原生曲库桥接，可使用「在线快览」。";
        b.syncPushingPlaylist = "正在将 SPW 歌单推送到 Emby…";

        b.selectAlbumHint = "选择专辑查看歌曲";
        b.selectPlaylistHint = "选择歌单查看歌曲";
        b.selectArtistHint = "选择艺术家查看歌曲";
        b.searchTitleFmt = "搜索：%s";
        b.searchPlaceholder = "搜索歌曲、艺术家或专辑（按 Enter 搜索）";
        b.btnSearch = "搜索";
        b.tabAlbums = "专辑";
        b.tabPlaylists = "歌单";
        b.tabArtists = "艺术家";
        b.tabFavorites = "收藏";
        b.tabSearchResults = "搜索结果";
        b.labelLibrary = "音乐库";
        b.labelSort = "排序";

        b.accountCardTitle = "Emby 账户与服务器连接";
        b.badgeDpapi = "DPAPI 令牌加密";
        b.fieldServerAddress = "Emby 服务器地址（支持根路径或反代子路径，如 /emby）";
        b.fieldUsername = "用户名";
        b.placeholderUsername = "输入 Emby 用户名";
        b.fieldPassword = "密码";
        b.placeholderPasswordReconnect = "重新登录或切换账号时输入密码";
        b.placeholderPasswordInitial = "输入登录密码（允许空密码账号）";
        b.checkboxAllowHttp = "明确允许 HTTP（仅用于可信局域网，如 http://192.168.x.x:8096）";
        b.btnLogoutForget = "退出并忘记";
        b.btnConnecting = "正在连接…";
        b.btnConnectSave = "连接并保存";
        b.confirmForgetPrompt = "确认退出此 Emby 账户并清除本设备保存的加密会话？";
        b.btnCancel = "取消";
        b.btnConfirmForget = "确认忘记";

        b.headerAlbums = "专辑列表";
        b.headerPlaylists = "歌单列表";
        b.headerArtists = "艺术家列表";
        b.badgeItemsCountFmt = "%d 项";
        b.badgeTracksCountFmt = "%d 首";
        b.emptyListLoading = "正在加载列表…";
        b.emptyListNotConnected = "尚未连接 Emby";
        b.emptyListNone = "暂无可用内容";
        b.emptyListLoadingDesc = "请稍候，正在从 Emby 服务器获取数据";
        b.emptyListNotConnectedDesc = "完成上方账户连接后即可浏览专辑、歌单与艺术家";
        b.emptyListNoneDesc = "当前分类下没有找到条目";
        b.unknownValue = "未知";
        b.unknownArtist = "未知艺术家";
        b.unknownAlbum = "未知专辑";
        b.btnLoadMore = "加载更多";
        b.btnLoadMoreSongs = "加载更多歌曲";
        b.songPanelEmptyHint = "选择专辑、歌单、艺术家、收藏或搜索以查看曲目";
        b.songPanelCountHintFmt = "共 %d 首歌曲 · 双击曲目可直接播放";
        b.btnPlayAll = "播放全部";
        b.btnPlaySelected = "播放选中";
        b.colTitle = "标题";
        b.colArtist = "艺术家";
        b.colAlbum = "专辑";
        b.colDuration = "时长";
        b.emptySongsLoading = "正在加载歌曲…";
        b.emptySongsWaiting = "等待连接 Emby 音乐库";
        b.emptySongsNoMatch = "未找到匹配的歌曲";
        b.emptySongsNoFavs = "暂无收藏歌曲";
        b.emptySongsListEmpty = "此列表暂无歌曲";
        b.emptySongsNoneSelected = "尚未选择列表项";
        b.emptySongsLoadingDesc = "正在请求曲目详情，请稍候";
        b.emptySongsWaitingDesc = "连接 Emby 服务器后即可浏览并播放歌曲";
        b.emptySongsNoMatchDesc = "请尝试更换关键词重新搜索";
        b.emptySongsNoFavsDesc = "在 Emby 中将喜欢的歌曲标为收藏后会在此显示";
        b.emptySongsListEmptyDesc = "该条目中不包含可播放的音轨";
        b.emptySongsNoneSelectedDesc = "从左侧列表点击任意专辑、歌单或艺术家以加载曲目";

        b.syncNever = "尚未同步";
        b.syncConsoleTitle = "Emby → SPW 原生曲库同步";
        b.syncConsoleSubtitle = "像本地曲库一样在 SPW 的「歌曲 / 专辑 / 艺术家 / 歌单 / 收藏」原生界面浏览与播放 Emby 音乐。";
        b.badgeBridgeReady = "原生曲库桥接就绪";
        b.badgeQuickBrowseOnly = "仅在线快览模式";
        b.metricSyncedTracks = "已同步歌曲";
        b.metricSyncedArtists = "已同步艺术家";
        b.metricSyncedPlaylists = "已同步歌单";
        b.metricLastSync = "上次同步时间";
        b.metricTracksShort = "歌曲";
        b.metricArtistsShort = "艺术家";
        b.metricPlaylistsShort = "歌单";
        b.metricTracksValueFmt = "%d 首";
        b.metricArtistsValueFmt = "%d 位";
        b.metricPlaylistsValueFmt = "%d 个";
        b.labelLastSyncCompactFmt = "上次同步：%s";
        b.btnSyncing = "正在同步…";
        b.btnSyncNow = "立即同步到 SPW 曲库";
        b.btnClearImported = "清除已导入曲库";
        b.confirmClearPrompt = "确认从 SPW 曲库移除所有由 Emby 导入的歌曲与同步歌单？（绝不删除任何本地音乐文件或自建歌单）";
        b.btnConfirmClear = "确认清除";
        b.cacheUsageSummaryFmt = "音频缓存 %s / %s · 封面缓存 %s / %s";
        b.btnOpenDataDir = "打开数据目录";
        b.noticeOpenDataDirFailedFmt = "无法打开数据目录：%s";
        b.btnRefreshEmbyLibrary = "刷新 Emby 媒体库";
        b.btnRefreshingEmbyLibrary = "正在通知 Emby…";
        b.noticeEmbyLibraryRefreshTriggered = "已触发 Emby 服务端扫描媒体库，稍后可点击同步获取变更。";
        b.errAdminRequired = "当前账号不是 Emby 管理员或未开启管理员操作开关";
        b.errRefreshLibraryFailedFmt = "触发 Emby 扫库失败：%s";

        b.optionsCardTitle = "同步范围与双向同步选项";
        b.optionsSelectLibrariesHint = "选择要同步的 Emby 音乐库（不勾选具体库即同步全部音乐库）";
        b.optAutoSyncTitle = "启动时自动增量同步";
        b.optAutoSyncDesc = "SPW 启动并恢复 Emby 会话后自动同步新增歌曲、封面更新、收藏状态与已删除条目。";
        b.optScheduledSyncTitle = "后台定时增量同步";
        b.optScheduledSyncDesc = "在 SPW 保持运行时按设定间隔自动增量同步 Emby 新增歌曲与歌单变化。";
        b.intervalOff = "关闭";
        b.interval30m = "每 30 分钟";
        b.interval60m = "每 60 分钟";
        b.optArtistCoversTitle = "同步艺术家头图与红心";
        b.optArtistCoversDesc = "从 Emby 拉取艺术家照片与收藏状态并写入 SPW 艺术家页，自动保护你手动编辑过的头图。";
        b.optFavPlaylistTitle = "将 Emby 红心歌曲同步为「Emby 收藏」歌单";
        b.optFavPlaylistDesc = "将 Emby 中标红心的歌曲自动导入为 SPW 原生歌单「Emby 收藏」；在该歌单内增删歌曲也会自动双向同步 Emby 红心。";
        b.optRecentPlaylistTitle = "同步「Emby 最近新增」智能歌单（最近 50 首）";
        b.optRecentPlaylistDesc = "按 Emby 入库时间自动生成只读歌单「Emby 最近新增」，方便快速回听刚入库的新专辑与单曲。";
        b.optEmbyLyricsTitle = "启用 Emby 歌词提供（支持与歌词插件协作）";
        b.optEmbyLyricsDesc = "开启时优先从 Emby 读取外挂 .lrc 与内嵌歌词；关闭后完全交由 SPW 及第三方歌词插件处理。";
        b.optAdminActionsTitle = "允许 Emby 管理员操作（默认关闭）";
        b.optAdminActionsDesc = "开启后可在同步控制台一键触发 Emby 服务端扫描刷新媒体库（需登录 Emby 管理员账号）。";
        b.optAdminActionsNotAdminDesc = "当前登录的 Emby 账号不是管理员，无法开启管理员操作。";
        b.optBiSyncTitle = "启用红心与歌单双向同步";
        b.optBiSyncDesc = "在 SPW 原生界面对 Emby 歌曲/艺术家点红心，或向已同步歌单增删曲目时，自动写回 Emby 服务器。";
        b.optAutoPushTitle = "自动推送新建的纯 Emby 歌单";
        b.optAutoPushDesc = "在 SPW 中新建且全部由 Emby 歌曲组成的歌单将自动创建到 Emby 并开启双向同步。";

        b.pushCardTitle = "推送 SPW 歌单到 Emby";
        b.pushCardDesc = "在 SPW 中组建的歌单如果包含 Emby 曲目，可在此一键推送到 Emby 服务器并保持双向同步。";
        b.btnRefreshPlaylists = "刷新歌单";
        b.pushBridgeUnavailable = "原生曲库桥接不可用。";
        b.pushEmptyHint = "暂无待推送的本地 SPW 歌单（已在 SPW 创建新歌单并加入 Emby 歌曲后，点击「刷新歌单」即可看到）。";
        b.pushTrackCountFmt = "包含 %d 首歌曲";
        b.btnPushing = "推送中…";
        b.btnPushToEmby = "推送到 Emby";

        b.statusBarTip = "同步后请在 SPW 原生歌曲/专辑/艺术家/歌单页浏览播放（兼容歌词插件）";
        b.badgeRestoring = "正在恢复会话…";
        b.badgeConnected = "● 已连接";
        b.badgeDisconnected = "○ 未连接";
        b.btnSyncConsole = "同步控制台";
        b.btnQuickBrowse = "在线快览";
        b.btnRefresh = "刷新";
        b.btnClearCache = "清理缓存";
        b.btnCollapseAccount = "收起账户";
        b.btnManageAccount = "账户管理";
        return b.build();
    }

    /** 台灣繁體中文：獨立以台灣日常用語與全形標點撰寫，經 speak-human-tw 規則核對。 */
    private static Strings buildZhTw() {
        var b = new Strings.Builder();
        b.permissionHelpToast =
                "Emby 頁面需要「允許修改應用程式行為與介面」權限。請先停用外掛再重新啟用並勾選；若已授權仍看不到頁面，請檢查相容性錯誤並回報 SPW 版本。";
        b.hostThemeUnavailable = "目前無法讀取 SPW 主題，因此無法顯示 Emby 頁面。請重新啟用外掛或確認 SPW 版本相容性。";
        b.sidebarUnavailableNotice = "側邊選單入口目前無法載入，仍可從模組設定開啟 Emby。";

        b.errCredentialsIncomplete = "登入憑證不完整，請重新登入";
        b.errInvalidServerAddress =
                "伺服器網址格式不正確。請輸入 HTTPS 網址（例如 https://emby.example.com），區域網路 HTTP 需勾選允許，且不可包含帳號、查詢參數或錨點";
        b.errConnectionClosedReconnect = "連線已中斷，請重新連線";
        b.errConnectionClosed = "連線已關閉";
        b.errInvalidJsonResponse = "伺服器未回傳有效的 Emby JSON 資料，請確認網址或反向代理路徑";
        b.errEnterUsername = "請輸入 Emby 使用者名稱";
        b.errAuthMissingToken = "驗證回應缺少權杖或使用者 ID，請確認 Emby 伺服器網址";
        b.errSavedSessionExpired = "已儲存的 Emby 登入狀態已失效，請重新登入";
        b.errNotLoggedIn = "尚未登入 Emby 帳號";
        b.errCoverUnavailable = "無法載入封面圖片";
        b.errPlaylistNameEmpty = "播放清單名稱不能為空白";
        b.errCreatePlaylistNoId = "Emby 建立播放清單後未回傳 ID";
        b.errResponseTooLarge = "伺服器回應資料過大";
        b.errHttpAuthFmt = "驗證失敗或登入已過期，請確認帳號密碼或重新登入（HTTP %d）";
        b.errHttpGenericFmt = "伺服器回傳 HTTP %d，請檢查 Emby 網址、資源與伺服器狀態";
        b.errTlsFailed = "TLS 憑證驗證失敗，請檢查伺服器憑證與系統時間";
        b.errTimeout = "連線或讀取逾時，請檢查網路狀態後重試";
        b.errConnectionInterrupted = "無法連線或讀取中斷，請檢查 Emby 伺服器網址與網路後重試";

        b.errLoopbackUnavailable = "本機串流服務暫時無法使用，請重新連線";
        b.errAudioInvalidPartial = "音訊串流格式錯誤：不完整的分段回應";
        b.errAudioRangeMismatch = "音訊串流格式錯誤：回傳區段與請求不符";
        b.errAudioErrorDocument = "音訊網址回傳了錯誤頁面，請確認權限或曲目是否仍存在";
        b.errAudioXmlJsonRejected = "音訊網址回傳了 XML 或 JSON 錯誤，已攔截以免送入播放器";
        b.errAudioReadInterrupted = "音訊讀取中斷，請檢查網路後再點一次播放";

        b.sortName = "名稱";
        b.sortDateAdded = "最近新增";
        b.sortYear = "發行年份";
        b.sortRandom = "隨機探索";
        b.allLibraries = "全部音樂庫";
        b.unnamedLibrary = "未命名媒體庫";
        b.embyPlaylistLabel = "Emby 播放清單";
        b.artistAlbumCountFmt = "%d 張專輯";
        b.artistLabel = "藝術家";

        b.compatChecking = "正在檢查 SPW 相容性";
        b.compatAllReady = "SPW 原生播放與音樂庫同步檢查通過";
        b.compatPlaybackOnly = "SPW 原生播放檢查通過（原生音樂庫橋接未就緒）";
        b.compatUnavailableFmt = "無法使用原生播放：%s";
        b.noticeReportingFailed = "Emby 播放進度回報失敗，不影響音樂播放";
        b.noticeMetadataFailed = "原生封面或歌詞載入失敗，不影響音樂播放";
        b.errConnectFirst = "請先連線到 Emby 伺服器";
        b.errBridgeUnavailable = "目前的 SPW 版本不支援原生音樂庫橋接";
        b.errSyncFailedFmt = "同步失敗：%s";
        b.errClearFailedFmt = "清除失敗：%s";
        b.errPushFailedFmt = "推送失敗：%s";
        b.noticeCacheClearFailed = "清除快取失敗，請檢查磁碟存取權限";
        b.statusSubmittingQueue = "正在建立原生播放佇列…";
        b.statusQueueSubmittedFmt = "已送出 %d 首歌曲到 SPW 原生播放佇列，請從下方播放列控制";
        b.errPlayFailedFmt = "播放失敗：%s";
        b.noticeCacheCleared = "已清除音訊與封面快取";
        b.errGenericOperationFmt = "操作失敗（%s），請確認 SPW 版本或稍後再試";

        b.syncSummaryBaseFmt = "同步完成：%d 首歌曲、%d 位藝術家、%d 個播放清單";
        b.syncSummaryRemovedFmt = "（已移除 %d 首刪除的曲目）";
        b.syncProgressFetchingSongs = "正在取得 Emby 歌曲清單…";
        b.syncProgressFetchingSongsCountFmt = "正在取得 Emby 歌曲… 已讀取 %d 首";
        b.syncProgressSyncingTracksFmt = "正在將 %d 首歌曲寫入 SPW 原生音樂庫…";
        b.syncProgressRebuildingIndex = "正在重建 SPW 專輯與藝術家索引…";
        b.syncProgressSyncingArtists = "正在同步藝術家頭像與最愛狀態…";
        b.syncProgressSyncingPlaylists = "正在同步 Emby 播放清單…";
        b.favoritesPlaylistTitle = "Emby 最愛";
        b.favoritesPlaylistDesc = "與 Emby 最愛歌曲自動雙向同步";
        b.recentPlaylistTitle = "Emby 最近新增";
        b.recentPlaylistDesc = "自動同步 Emby 最近新增的 50 首歌曲（唯讀智慧播放清單）";
        b.syncProgressClearing = "正在清除已匯入的 Emby 音樂庫…";
        b.syncProgressClearedFmt = "已清除 SPW 中全部匯入的 Emby 曲目（%d 首）與同步播放清單。";
        b.noticeAutoPushedPlaylistFmt = "已將新建播放清單「%s」同步到 Emby";
        b.playlistAlreadyLinkedFmt = "播放清單「%s」已和 Emby 連動";
        b.playlistPushedFmt = "已將播放清單「%s」同步到 Emby";
        b.errPlaylistNotFound = "找不到指定的 SPW 播放清單";
        b.errPlaylistNoEmbySongs = "這份播放清單裡沒有 Emby 歌曲，無法推送";

        b.statusWelcome = "請輸入 Emby 伺服器網址與帳號，登入後會以 Windows 加密保存登入狀態。";
        b.statusConnectedFmt = "已連線：%s";
        b.statusConnecting = "正在連線到 Emby 伺服器…";
        b.statusLoading = "載入中…";
        b.statusLoggedOut = "已登出，請重新連線到 Emby 伺服器。";
        b.statusCredRestoreFailed = "無法還原加密憑證，請重新登入 Emby。";
        b.statusEnterSearchTerm = "請輸入搜尋關鍵字";
        b.statusSelectSongFirst = "請先選取一首歌曲";
        b.statusLoadedFavoritesFmt = "已載入 %d 首最愛歌曲。";
        b.statusNoFavorites = "這個音樂庫裡目前沒有最愛歌曲。";
        b.statusLoadedItemsFmt = "已載入 %d 個項目，點選即可檢視曲目。";
        b.statusItemTrackCountFmt = "%s · %d 首";
        b.statusLoadedSongsFmt = "已載入 %d 首歌曲";
        b.statusProcessingPrefix = "處理中 · ";

        b.credentialDefaultHint = "只會以 Windows DPAPI 加密儲存登入權杖，不會保留明文密碼。";
        b.credentialRestoreFailed = "加密憑證還原失敗，請重新輸入帳號與密碼。";
        b.credentialSaving = "正在加密儲存 Emby 登入權杖…";
        b.credentialRestored = "已還原這部裝置儲存的 Emby 登入狀態。";
        b.credentialSaved = "Emby 登入權杖已透過 Windows 加密儲存。";
        b.credentialSaveFailed = "加密憑證儲存失敗，原本的憑證仍會保留。";
        b.credentialForgetting = "正在清除這部裝置的 Emby 登入資料…";
        b.credentialForgotten = "已清除這部裝置儲存的 Emby 登入憑證。";
        b.credentialDeleteFailed = "無法刪除憑證，請檢查磁碟存取權限。";

        b.syncDefaultHint = "連線 Emby 後，就能把歌曲、藝術家頭像與播放清單直接同步到 SPW 原生音樂庫。";
        b.syncConfigSaveFailed = "無法儲存同步設定，請檢查磁碟存取權限。";
        b.syncBridgeUnavailableBrowseHint = "目前的 SPW 版本無法使用原生音樂庫橋接，但仍可用「線上快覽」直接播放。";
        b.syncStartingAuto = "啟動自動同步中…";
        b.syncStartingScheduled = "背景排程增量同步中…";
        b.syncStartingManual = "正在同步 Emby → SPW 原生音樂庫…";
        b.syncClearedNotice = "已清除所有從 Emby 匯入的曲目與同步播放清單（本機檔案完全不受影響）。";
        b.syncConnectedNoBridge = "已連線到 Emby；目前無法使用原生音樂庫橋接，可先使用「線上快覽」。";
        b.syncPushingPlaylist = "正在將 SPW 播放清單推送到 Emby…";

        b.selectAlbumHint = "選擇專輯檢視歌曲";
        b.selectPlaylistHint = "選擇播放清單檢視歌曲";
        b.selectArtistHint = "選擇藝術家檢視歌曲";
        b.searchTitleFmt = "搜尋：%s";
        b.searchPlaceholder = "搜尋歌曲、藝術家或專輯（按 Enter 搜尋）";
        b.btnSearch = "搜尋";
        b.tabAlbums = "專輯";
        b.tabPlaylists = "播放清單";
        b.tabArtists = "藝術家";
        b.tabFavorites = "最愛";
        b.tabSearchResults = "搜尋結果";
        b.labelLibrary = "音樂庫";
        b.labelSort = "排序";

        b.accountCardTitle = "Emby 帳號與伺服器連線";
        b.badgeDpapi = "DPAPI 權杖加密";
        b.fieldServerAddress = "Emby 伺服器網址（支援根路徑或反向代理子路徑，例如 /emby）";
        b.fieldUsername = "使用者名稱";
        b.placeholderUsername = "輸入 Emby 使用者名稱";
        b.fieldPassword = "密碼";
        b.placeholderPasswordReconnect = "重新登入或切換帳號時輸入密碼";
        b.placeholderPasswordInitial = "輸入登入密碼（支援無密碼帳號）";
        b.checkboxAllowHttp = "明確允許 HTTP（僅限受信任的區域網路，例如 http://192.168.x.x:8096）";
        b.btnLogoutForget = "登出並清除憑證";
        b.btnConnecting = "連線中…";
        b.btnConnectSave = "連線並儲存";
        b.confirmForgetPrompt = "確定要登出這個 Emby 帳號並清除這部裝置儲存的加密憑證嗎？";
        b.btnCancel = "取消";
        b.btnConfirmForget = "確定清除";

        b.headerAlbums = "專輯清單";
        b.headerPlaylists = "播放清單";
        b.headerArtists = "藝術家清單";
        b.badgeItemsCountFmt = "%d 項";
        b.badgeTracksCountFmt = "%d 首";
        b.emptyListLoading = "載入清單中…";
        b.emptyListNotConnected = "尚未連線 Emby";
        b.emptyListNone = "沒有可顯示的項目";
        b.emptyListLoadingDesc = "請稍候，正在從 Emby 伺服器讀取資料";
        b.emptyListNotConnectedDesc = "完成上方的帳號連線後，就能瀏覽專輯、播放清單與藝術家";
        b.emptyListNoneDesc = "這個分類下找不到任何項目";
        b.unknownValue = "未知";
        b.unknownArtist = "未知藝術家";
        b.unknownAlbum = "未知專輯";
        b.btnLoadMore = "載入更多";
        b.btnLoadMoreSongs = "載入更多歌曲";
        b.songPanelEmptyHint = "選擇專輯、播放清單、藝術家、最愛或使用搜尋來檢視曲目";
        b.songPanelCountHintFmt = "共 %d 首歌曲 · 連點兩下即可播放";
        b.btnPlayAll = "全部播放";
        b.btnPlaySelected = "播放選取曲目";
        b.colTitle = "標題";
        b.colArtist = "藝術家";
        b.colAlbum = "專輯";
        b.colDuration = "長度";
        b.emptySongsLoading = "載入歌曲中…";
        b.emptySongsWaiting = "等待連線 Emby 音樂庫";
        b.emptySongsNoMatch = "找不到符合的歌曲";
        b.emptySongsNoFavs = "目前沒有最愛歌曲";
        b.emptySongsListEmpty = "這份清單裡沒有歌曲";
        b.emptySongsNoneSelected = "尚未選取項目";
        b.emptySongsLoadingDesc = "正在讀取曲目資料，請稍候";
        b.emptySongsWaitingDesc = "連線到 Emby 伺服器後就能瀏覽並播放歌曲";
        b.emptySongsNoMatchDesc = "請換個關鍵字重新搜尋";
        b.emptySongsNoFavsDesc = "在 Emby 裡將喜歡的歌曲加入最愛後，就會出現在這裡";
        b.emptySongsListEmptyDesc = "這個項目裡沒有可播放的音軌";
        b.emptySongsNoneSelectedDesc = "從左側點選任一張專輯、播放清單或藝術家即可載入曲目";

        b.syncNever = "尚未同步";
        b.syncConsoleTitle = "Emby → SPW 原生音樂庫同步";
        b.syncConsoleSubtitle = "像本機檔案一樣，直接在 SPW 原生的「歌曲／專輯／藝術家／播放清單」介面瀏覽並播放 Emby 音樂。";
        b.badgeBridgeReady = "原生音樂庫橋接就緒";
        b.badgeQuickBrowseOnly = "僅線上快覽模式";
        b.metricSyncedTracks = "已同步歌曲";
        b.metricSyncedArtists = "已同步藝術家";
        b.metricSyncedPlaylists = "已同步播放清單";
        b.metricLastSync = "上次同步時間";
        b.metricTracksShort = "歌曲";
        b.metricArtistsShort = "藝術家";
        b.metricPlaylistsShort = "播放清單";
        b.metricTracksValueFmt = "%d 首";
        b.metricArtistsValueFmt = "%d 位";
        b.metricPlaylistsValueFmt = "%d 個";
        b.labelLastSyncCompactFmt = "上次同步：%s";
        b.btnSyncing = "同步中…";
        b.btnSyncNow = "立即同步到 SPW 音樂庫";
        b.btnClearImported = "清除已匯入音樂庫";
        b.confirmClearPrompt = "確定要從 SPW 移除所有由 Emby 匯入的歌曲與同步播放清單嗎？（絕不會刪除任何本機音樂或自建播放清單）";
        b.btnConfirmClear = "確定清除";
        b.cacheUsageSummaryFmt = "音訊快取 %s / %s · 封面快取 %s / %s";
        b.btnOpenDataDir = "開啟資料目錄";
        b.noticeOpenDataDirFailedFmt = "無法開啟資料目錄：%s";
        b.btnRefreshEmbyLibrary = "掃描 Emby 媒體庫";
        b.btnRefreshingEmbyLibrary = "正在通知 Emby…";
        b.noticeEmbyLibraryRefreshTriggered = "已通知 Emby 伺服器掃描媒體庫，稍後可點選同步取得最新變動。";
        b.errAdminRequired = "目前帳號沒有 Emby 管理員權限，或尚未開啟管理員操作開關";
        b.errRefreshLibraryFailedFmt = "觸發 Emby 媒體庫掃描失敗：%s";

        b.optionsCardTitle = "同步範圍與雙向同步設定";
        b.optionsSelectLibrariesHint = "選擇要同步的 Emby 音樂庫（若未指定則同步全部音樂庫）";
        b.optAutoSyncTitle = "啟動時自動增量同步";
        b.optAutoSyncDesc = "SPW 啟動並恢復 Emby 連線後，自動同步新加入的歌曲、封面異動、最愛狀態與已移除曲目。";
        b.optScheduledSyncTitle = "背景排程增量同步";
        b.optScheduledSyncDesc = "SPW 持續開啟時，依照設定間隔自動在背景增量同步 Emby 新增歌曲與播放清單變動。";
        b.intervalOff = "關閉";
        b.interval30m = "每 30 分鐘";
        b.interval60m = "每 60 分鐘";
        b.optArtistCoversTitle = "同步藝術家頭像與最愛";
        b.optArtistCoversDesc = "從 Emby 取得藝術家照片與最愛狀態並寫入 SPW 藝術家頁面，同時保護你手動更換過的頭像。";
        b.optFavPlaylistTitle = "將 Emby 最愛歌曲同步為「Emby 最愛」播放清單";
        b.optFavPlaylistDesc = "將 Emby 裡標記最愛的歌曲自動匯入成 SPW 原生播放清單「Emby 最愛」；在清單中增減曲目也會自動雙向同步回 Emby。";
        b.optRecentPlaylistTitle = "同步「Emby 最近新增」智慧播放清單（最近 50 首）";
        b.optRecentPlaylistDesc = "依照 Emby 新增時間自動整理唯讀播放清單「Emby 最近新增」，方便快速回聽剛加入的新專輯與單曲。";
        b.optEmbyLyricsTitle = "啟用 Emby 歌詞提供（支援與歌詞外掛協作）";
        b.optEmbyLyricsDesc = "開啟時會優先從 Emby 讀取獨立 .lrc 檔案與內嵌歌詞；關閉後則完全交給 SPW 與其他第三方歌詞外掛處理。";
        b.optAdminActionsTitle = "允許 Emby 管理員操作（預設關閉）";
        b.optAdminActionsDesc = "開啟後可在同步控制台直接觸發 Emby 伺服器掃描更新媒體庫（需登入 Emby 管理員帳號）。";
        b.optAdminActionsNotAdminDesc = "目前登入的 Emby 帳號沒有管理員權限，無法開啟這項功能。";
        b.optBiSyncTitle = "啟用最愛與播放清單雙向同步";
        b.optBiSyncDesc = "在 SPW 原生介面變更 Emby 歌曲或藝術家的最愛狀態，或在已同步播放清單內增減曲目時，自動同步回 Emby 伺服器。";
        b.optAutoPushTitle = "自動推送新建的純 Emby 播放清單";
        b.optAutoPushDesc = "在 SPW 新建且全部由 Emby 歌曲組成的播放清單，會自動建立到 Emby 並開啟雙向同步。";

        b.pushCardTitle = "推送 SPW 播放清單到 Emby";
        b.pushCardDesc = "在 SPW 裡建立的播放清單如果包含 Emby 曲目，可以在這裡直接推送到 Emby 伺服器並保持雙向同步。";
        b.btnRefreshPlaylists = "重新整理清單";
        b.pushBridgeUnavailable = "原生音樂庫橋接目前無法使用。";
        b.pushEmptyHint = "目前沒有可推送的本機 SPW 播放清單（在 SPW 建立新清單並加入 Emby 歌曲後，點一下「重新整理清單」就會顯示）。";
        b.pushTrackCountFmt = "共 %d 首歌曲";
        b.btnPushing = "推送中…";
        b.btnPushToEmby = "推送到 Emby";

        b.statusBarTip = "同步完成後，可直接在 SPW 原生歌曲／專輯／藝術家／播放清單頁瀏覽播放（相容歌詞外掛）";
        b.badgeRestoring = "還原連線中…";
        b.badgeConnected = "● 已連線";
        b.badgeDisconnected = "○ 未連線";
        b.btnSyncConsole = "同步控制台";
        b.btnQuickBrowse = "線上快覽";
        b.btnRefresh = "重新整理";
        b.btnClearCache = "清除快取";
        b.btnCollapseAccount = "收合帳號";
        b.btnManageAccount = "帳號管理";
        return b.build();
    }

    private static Strings buildEn() {
        var b = new Strings.Builder();
        b.permissionHelpToast =
                "The Emby page requires the \"Modify app behavior and UI\" permission. Disable, re-enable, and grant it; if the page still does not appear, check compatibility logs and report your SPW version.";
        b.hostThemeUnavailable =
                "Host theme is unavailable, so the Emby page cannot be displayed. Restart the plugin or check SPW compatibility.";
        b.sidebarUnavailableNotice =
                "Sidebar shortcut is unavailable; you can still open Emby from Mod Settings.";

        b.errCredentialsIncomplete = "Saved credentials are incomplete. Please sign in again.";
        b.errInvalidServerAddress =
                "Invalid server URL. Enter an HTTPS URL (e.g. https://emby.example.com), check Allow HTTP for trusted LANs, and omit credentials, queries, or fragments.";
        b.errConnectionClosedReconnect = "Connection closed. Please reconnect.";
        b.errConnectionClosed = "Connection closed";
        b.errInvalidJsonResponse =
                "Protocol error: server did not return valid Emby JSON. Check the URL or reverse proxy path.";
        b.errEnterUsername = "Please enter your Emby username.";
        b.errAuthMissingToken =
                "Authentication response is missing a token or user ID. Verify your Emby server URL.";
        b.errSavedSessionExpired = "Saved Emby session has expired. Please sign in again.";
        b.errNotLoggedIn = "Not signed in to Emby.";
        b.errCoverUnavailable = "Artwork unavailable";
        b.errPlaylistNameEmpty = "Playlist name cannot be empty.";
        b.errCreatePlaylistNoId = "Emby did not return an ID for the created playlist.";
        b.errResponseTooLarge = "Server response is too large.";
        b.errHttpAuthFmt = "Authentication failed or session expired. Check credentials or sign in again (HTTP %d).";
        b.errHttpGenericFmt = "Server returned HTTP %d. Check the Emby URL, resource, and server status.";
        b.errTlsFailed = "TLS verification failed. Check the server certificate and system clock.";
        b.errTimeout = "Connection or read timed out. Check your network and try again.";
        b.errConnectionInterrupted =
                "Unable to connect or stream interrupted. Check your Emby server URL and network.";

        b.errLoopbackUnavailable = "Local stream proxy is unavailable. Please reconnect.";
        b.errAudioInvalidPartial = "Audio protocol error: invalid partial response.";
        b.errAudioRangeMismatch = "Audio protocol error: response range does not match request.";
        b.errAudioErrorDocument =
                "Audio endpoint returned an error document. Check permissions or whether the track still exists.";
        b.errAudioXmlJsonRejected = "Audio endpoint returned XML/JSON error and was rejected.";
        b.errAudioReadInterrupted = "Audio stream interrupted. Check your network and play again.";

        b.sortName = "Name";
        b.sortDateAdded = "Date Added";
        b.sortYear = "Year";
        b.sortRandom = "Random";
        b.allLibraries = "All Music Libraries";
        b.unnamedLibrary = "Unnamed Library";
        b.embyPlaylistLabel = "Emby Playlist";
        b.artistAlbumCountFmt = "%d albums";
        b.artistLabel = "Artist";

        b.compatChecking = "Checking SPW compatibility";
        b.compatAllReady = "SPW native playback and library sync checks passed";
        b.compatPlaybackOnly = "SPW native playback passed (native library bridge unavailable)";
        b.compatUnavailableFmt = "Native playback unavailable: %s";
        b.noticeReportingFailed = "Emby playback reporting failed; audio playback is unaffected.";
        b.noticeMetadataFailed = "Native artwork or lyrics hook failed; audio playback is unaffected.";
        b.errConnectFirst = "Please connect to an Emby server first.";
        b.errBridgeUnavailable = "Native library bridge is unavailable for this SPW version.";
        b.errSyncFailedFmt = "Sync failed: %s";
        b.errClearFailedFmt = "Clear failed: %s";
        b.errPushFailedFmt = "Push failed: %s";
        b.noticeCacheClearFailed = "Failed to clear cache. Check disk permissions.";
        b.statusSubmittingQueue = "Submitting native playback queue…";
        b.statusQueueSubmittedFmt = "Submitted %d tracks to SPW native queue; control playback from the player bar.";
        b.errPlayFailedFmt = "Playback failed: %s";
        b.noticeCacheCleared = "Audio and artwork caches cleared.";
        b.errGenericOperationFmt = "Operation failed (%s). Check SPW compatibility or retry.";

        b.syncSummaryBaseFmt = "Sync complete: %d tracks, %d artists, %d playlists";
        b.syncSummaryRemovedFmt = " (removed %d deleted tracks)";
        b.syncProgressFetchingSongs = "Fetching Emby tracks…";
        b.syncProgressFetchingSongsCountFmt = "Fetching Emby tracks… %d loaded";
        b.syncProgressSyncingTracksFmt = "Syncing %d tracks into SPW native library…";
        b.syncProgressRebuildingIndex = "Rebuilding SPW album and artist index…";
        b.syncProgressSyncingArtists = "Syncing artist portraits and favorites…";
        b.syncProgressSyncingPlaylists = "Syncing Emby playlists…";
        b.favoritesPlaylistTitle = "Emby Favorites";
        b.favoritesPlaylistDesc = "Automatically two-way synced with Emby favorite tracks";
        b.recentPlaylistTitle = "Emby Recently Added";
        b.recentPlaylistDesc = "Top 50 recently added Emby tracks (read-only smart playlist)";
        b.syncProgressClearing = "Clearing imported Emby library…";
        b.syncProgressClearedFmt = "Cleared all imported Emby tracks (%d) and synced playlists from SPW.";
        b.noticeAutoPushedPlaylistFmt = "Synced new playlist \"%s\" to Emby";
        b.playlistAlreadyLinkedFmt = "Playlist \"%s\" is already linked to Emby";
        b.playlistPushedFmt = "Synced playlist \"%s\" to Emby";
        b.errPlaylistNotFound = "Selected SPW playlist was not found.";
        b.errPlaylistNoEmbySongs = "Playlist contains no Emby tracks and cannot be pushed.";

        b.statusWelcome = "Enter your Emby server URL and account. Your session token is encrypted with Windows DPAPI.";
        b.statusConnectedFmt = "Connected: %s";
        b.statusConnecting = "Connecting to Emby server…";
        b.statusLoading = "Loading…";
        b.statusLoggedOut = "Signed out. Connect to an Emby server to continue.";
        b.statusCredRestoreFailed = "Could not restore saved credentials. Please sign in again.";
        b.statusEnterSearchTerm = "Enter a search query";
        b.statusSelectSongFirst = "Select a track first";
        b.statusLoadedFavoritesFmt = "Loaded %d favorite tracks.";
        b.statusNoFavorites = "No favorite tracks in this library.";
        b.statusLoadedItemsFmt = "Loaded %d items. Select one to view tracks.";
        b.statusItemTrackCountFmt = "%s · %d tracks";
        b.statusLoadedSongsFmt = "Loaded %d tracks";
        b.statusProcessingPrefix = "Working · ";

        b.credentialDefaultHint = "Only a Windows DPAPI-encrypted session token is stored; passwords are never saved.";
        b.credentialRestoreFailed = "Failed to decrypt saved credentials. Please sign in again.";
        b.credentialSaving = "Encrypting and saving Emby session token…";
        b.credentialRestored = "Restored saved Emby session for this device.";
        b.credentialSaved = "Emby session token saved with Windows DPAPI encryption.";
        b.credentialSaveFailed = "Failed to save encrypted credentials; previous token was kept.";
        b.credentialForgetting = "Removing saved Emby session…";
        b.credentialForgotten = "Forgot saved Emby session credentials on this device.";
        b.credentialDeleteFailed = "Failed to remove saved credentials. Check disk permissions.";

        b.syncDefaultHint = "Connect to Emby to sync tracks, artist portraits, and playlists into SPW's native library.";
        b.syncConfigSaveFailed = "Failed to save sync settings. Check disk permissions.";
        b.syncBridgeUnavailableBrowseHint =
                "Native library bridge is unavailable for this SPW version; Quick Browse playback still works.";
        b.syncStartingAuto = "Running startup auto-sync…";
        b.syncStartingScheduled = "Running scheduled incremental sync…";
        b.syncStartingManual = "Starting Emby → SPW native library sync…";
        b.syncClearedNotice = "Cleared all imported Emby tracks and synced playlists (local files untouched).";
        b.syncConnectedNoBridge = "Connected to Emby. Native library bridge is disabled; use Quick Browse.";
        b.syncPushingPlaylist = "Pushing SPW playlist to Emby…";

        b.selectAlbumHint = "Select an album to view tracks";
        b.selectPlaylistHint = "Select a playlist to view tracks";
        b.selectArtistHint = "Select an artist to view tracks";
        b.searchTitleFmt = "Search: %s";
        b.searchPlaceholder = "Search tracks, artists, or albums (press Enter)";
        b.btnSearch = "Search";
        b.tabAlbums = "Albums";
        b.tabPlaylists = "Playlists";
        b.tabArtists = "Artists";
        b.tabFavorites = "Favorites";
        b.tabSearchResults = "Results";
        b.labelLibrary = "Library";
        b.labelSort = "Sort";

        b.accountCardTitle = "Emby Account & Server Connection";
        b.badgeDpapi = "DPAPI Token";
        b.fieldServerAddress = "Emby Server URL (root or reverse-proxy subpath, e.g. /emby)";
        b.fieldUsername = "Username";
        b.placeholderUsername = "Enter Emby username";
        b.fieldPassword = "Password";
        b.placeholderPasswordReconnect = "Enter password to re-authenticate or switch accounts";
        b.placeholderPasswordInitial = "Enter password (blank allowed if configured)";
        b.checkboxAllowHttp = "Explicitly allow HTTP (trusted LAN only, e.g. http://192.168.x.x:8096)";
        b.btnLogoutForget = "Sign Out & Forget";
        b.btnConnecting = "Connecting…";
        b.btnConnectSave = "Connect & Save";
        b.confirmForgetPrompt = "Sign out of this Emby account and erase the saved encrypted session on this device?";
        b.btnCancel = "Cancel";
        b.btnConfirmForget = "Confirm";

        b.headerAlbums = "Albums";
        b.headerPlaylists = "Playlists";
        b.headerArtists = "Artists";
        b.badgeItemsCountFmt = "%d items";
        b.badgeTracksCountFmt = "%d tracks";
        b.emptyListLoading = "Loading list…";
        b.emptyListNotConnected = "Not connected to Emby";
        b.emptyListNone = "Nothing to show";
        b.emptyListLoadingDesc = "Fetching items from your Emby server…";
        b.emptyListNotConnectedDesc = "Connect your Emby account above to browse albums, playlists, and artists.";
        b.emptyListNoneDesc = "No items found in this view.";
        b.unknownValue = "Unknown";
        b.unknownArtist = "Unknown Artist";
        b.unknownAlbum = "Unknown Album";
        b.btnLoadMore = "Load More";
        b.btnLoadMoreSongs = "Load More Tracks";
        b.songPanelEmptyHint = "Select an album, playlist, artist, favorites, or search to view tracks";
        b.songPanelCountHintFmt = "%d tracks · double-click to play";
        b.btnPlayAll = "Play All";
        b.btnPlaySelected = "Play Selected";
        b.colTitle = "Title";
        b.colArtist = "Artist";
        b.colAlbum = "Album";
        b.colDuration = "Time";
        b.emptySongsLoading = "Loading tracks…";
        b.emptySongsWaiting = "Waiting for Emby connection";
        b.emptySongsNoMatch = "No matching tracks";
        b.emptySongsNoFavs = "No favorite tracks";
        b.emptySongsListEmpty = "No tracks in this list";
        b.emptySongsNoneSelected = "No item selected";
        b.emptySongsLoadingDesc = "Loading track details…";
        b.emptySongsWaitingDesc = "Connect to your Emby server to browse and play tracks.";
        b.emptySongsNoMatchDesc = "Try a different search keyword.";
        b.emptySongsNoFavsDesc = "Favorite tracks in Emby will appear here.";
        b.emptySongsListEmptyDesc = "This item contains no playable audio tracks.";
        b.emptySongsNoneSelectedDesc = "Pick any album, playlist, or artist on the left to load tracks.";

        b.syncNever = "Never synced";
        b.syncConsoleTitle = "Emby → SPW Native Library Sync";
        b.syncConsoleSubtitle =
                "Browse and play Emby music inside SPW's native Songs, Albums, Artists, and Playlists views.";
        b.badgeBridgeReady = "Native Bridge Ready";
        b.badgeQuickBrowseOnly = "Quick Browse Only";
        b.metricSyncedTracks = "Synced Tracks";
        b.metricSyncedArtists = "Synced Artists";
        b.metricSyncedPlaylists = "Synced Playlists";
        b.metricLastSync = "Last Sync";
        b.metricTracksShort = "Tracks";
        b.metricArtistsShort = "Artists";
        b.metricPlaylistsShort = "Playlists";
        b.metricTracksValueFmt = "%d";
        b.metricArtistsValueFmt = "%d";
        b.metricPlaylistsValueFmt = "%d";
        b.labelLastSyncCompactFmt = "Last sync: %s";
        b.btnSyncing = "Syncing…";
        b.btnSyncNow = "Sync to SPW Library";
        b.btnClearImported = "Clear Imported Library";
        b.confirmClearPrompt =
                "Remove all Emby-imported tracks and synced playlists from SPW? (Local music files and local playlists are never touched.)";
        b.btnConfirmClear = "Confirm Clear";
        b.cacheUsageSummaryFmt = "Audio cache %s / %s · Artwork cache %s / %s";
        b.btnOpenDataDir = "Open Data Folder";
        b.noticeOpenDataDirFailedFmt = "Unable to open data folder: %s";
        b.btnRefreshEmbyLibrary = "Scan Emby Library";
        b.btnRefreshingEmbyLibrary = "Triggering scan…";
        b.noticeEmbyLibraryRefreshTriggered =
                "Triggered Emby server library scan. Sync again shortly to pull updates.";
        b.errAdminRequired = "Administrator privileges and the admin actions toggle are required.";
        b.errRefreshLibraryFailedFmt = "Failed to trigger Emby library scan: %s";

        b.optionsCardTitle = "Sync Scope & Two-Way Sync Options";
        b.optionsSelectLibrariesHint = "Select Emby music libraries to sync (leave unselected to sync all libraries)";
        b.optAutoSyncTitle = "Auto-sync on startup";
        b.optAutoSyncDesc = "Automatically sync new tracks, artwork changes, favorites, and removals after SPW restores your Emby session.";
        b.optScheduledSyncTitle = "Background scheduled incremental sync";
        b.optScheduledSyncDesc = "Automatically run incremental sync at the chosen interval while SPW stays open.";
        b.intervalOff = "Off";
        b.interval30m = "Every 30 min";
        b.interval60m = "Every 60 min";
        b.optArtistCoversTitle = "Sync artist portraits & favorites";
        b.optArtistCoversDesc = "Fetch artist portraits and favorite status from Emby into SPW while preserving manually edited avatars.";
        b.optFavPlaylistTitle = "Sync Emby favorites as \"Emby Favorites\" playlist";
        b.optFavPlaylistDesc = "Import Emby favorite tracks as a native SPW playlist; adding or removing tracks syncs Emby favorites both ways.";
        b.optRecentPlaylistTitle = "Sync \"Emby Recently Added\" smart playlist (latest 50)";
        b.optRecentPlaylistDesc = "Generate a read-only playlist of the 50 most recently added Emby tracks for quick listening.";
        b.optEmbyLyricsTitle = "Enable Emby lyrics provider (works with lyrics plugins)";
        b.optEmbyLyricsDesc = "When enabled, loads external .lrc and embedded lyrics from Emby first; disable to delegate 100% to SPW and third-party lyrics plugins.";
        b.optAdminActionsTitle = "Allow Emby administrator actions (Off by default)";
        b.optAdminActionsDesc = "Enables triggering an Emby server library scan from the Sync Console (requires an Emby admin account).";
        b.optAdminActionsNotAdminDesc = "The signed-in Emby account is not an administrator; admin actions are unavailable.";
        b.optBiSyncTitle = "Two-way sync for favorites & playlists";
        b.optBiSyncDesc = "Write favorite toggles and synced playlist edits from SPW back to your Emby server automatically.";
        b.optAutoPushTitle = "Auto-push new Emby-only playlists";
        b.optAutoPushDesc = "New SPW playlists containing only Emby tracks are created on Emby and kept in two-way sync automatically.";

        b.pushCardTitle = "Push SPW Playlists to Emby";
        b.pushCardDesc = "Push local SPW playlists that include Emby tracks to your Emby server and enable two-way sync.";
        b.btnRefreshPlaylists = "Refresh";
        b.pushBridgeUnavailable = "Native library bridge is unavailable.";
        b.pushEmptyHint = "No unlinked SPW playlists with Emby tracks found. Create one in SPW and click Refresh.";
        b.pushTrackCountFmt = "%d tracks";
        b.btnPushing = "Pushing…";
        b.btnPushToEmby = "Push to Emby";

        b.statusBarTip = "After syncing, browse in SPW's native Songs, Albums, Artists & Playlists views (lyrics plugin compatible)";
        b.badgeRestoring = "Restoring…";
        b.badgeConnected = "● Connected";
        b.badgeDisconnected = "○ Disconnected";
        b.btnSyncConsole = "Sync Console";
        b.btnQuickBrowse = "Quick Browse";
        b.btnRefresh = "Refresh";
        b.btnClearCache = "Clear Cache";
        b.btnCollapseAccount = "Hide Account";
        b.btnManageAccount = "Account";
        return b.build();
    }
}
