package com.gathin.tvhome;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Outline;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Compact MediaSession-backed Now Playing pill in the top bar: shows album art with a
 * circular progress ring and track title while idle, and expands on D-pad focus to expose
 * supported transport controls. Registers callbacks on all active sessions so state
 * transitions from STATE_NONE to PLAYING appear immediately with zero background polling.
 */
final class NowPlaying {
    private static final long PROGRESS_MS = 1000L;
    private static final long COALESCE_MS = 80L;

    interface Host {
        void focusDockFromPill();
        View nextRightView();
    }

    private static final class SessionEntry {
        final MediaController controller;
        final MediaController.Callback callback;

        SessionEntry(MediaController controller, MediaController.Callback callback) {
            this.controller = controller;
            this.callback = callback;
        }
    }

    private final Context ctx;
    private final Handler handler;
    private final Host host;
    private final View pill;
    private final ProgressRingView ring;
    private final ImageView artView;
    private final TextView titleView;
    private final View controlsWrap;
    private final ImageButton btnPrev;
    private final ImageButton btnPlayPause;
    private final ImageButton btnNext;

    private final MediaSessionManager manager;
    private final ComponentName listenerComponent;
    private final float density;
    private final Map<MediaSession.Token, SessionEntry> sessions = new HashMap<>();

    private MediaController active;
    private String lastTrackKey = "";
    private int titleMaxWidthPx = -1;
    private int pillEndPadPx = -1;
    private boolean hasArt;
    private boolean resumed;
    private boolean canPrev;
    private boolean canNext;

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            controllers -> NowPlaying.this.handler.post(() -> syncSessions(controllers));

    private final Runnable renderTask = this::render;

    private final Runnable syncControls = new Runnable() {
        @Override
        public void run() {
            applyLayout(hasAnyFocus());
        }
    };

    private int dp(int value) {
        return Math.round(value * density);
    }

    private int availableHeaderDp() {
        View parent = (View) pill.getParent();
        if (!(parent instanceof ViewGroup)) return Integer.MAX_VALUE;
        View header = (View) parent.getParent();
        if (header == null || header.getWidth() == 0) return Integer.MAX_VALUE;
        ViewGroup bar = (ViewGroup) parent;
        int siblingWidth = 0;
        int gap = dp(10);
        for (int i = bar.indexOfChild(pill) + 1; i < bar.getChildCount(); i++) {
            View child = bar.getChildAt(i);
            if (child.getVisibility() != View.VISIBLE) continue;
            int w = child.getWidth();
            if (w == 0) {
                child.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
                w = child.getMeasuredWidth();
            }
            siblingWidth += w + gap;
        }
        return Math.round((header.getWidth() - siblingWidth) / density);
    }

    private void applyLayout(boolean focused) {
        int availDp = availableHeaderDp();
        boolean tight = availDp < 456;
        boolean omitTitle = (!focused && tight) || (focused && availDp < 370);
        int titleVis = omitTitle ? View.GONE : View.VISIBLE;
        if (titleView.getVisibility() != titleVis) titleView.setVisibility(titleVis);
        int maxW = dp(tight ? 90 : 150);
        if (maxW != titleMaxWidthPx) {
            titleMaxWidthPx = maxW;
            titleView.setMaxWidth(maxW);
        }
        int endPad = dp(omitTitle ? (focused ? 8 : 6) : 12);
        if (endPad != pillEndPadPx) {
            pillEndPadPx = endPad;
            pill.setPaddingRelative(dp(6), 0, endPad, 0);
        }
        int ctrlVis = focused ? View.VISIBLE : View.GONE;
        if (controlsWrap.getVisibility() != ctrlVis) controlsWrap.setVisibility(ctrlVis);
        if (!omitTitle) titleView.setSelected(true);
    }

    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            updateRing();
            if (resumed && active != null) {
                PlaybackState st = active.getPlaybackState();
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING) {
                    handler.postDelayed(this, PROGRESS_MS);
                }
            }
        }
    };

    NowPlaying(Context ctx, Handler handler, View root, Host host) {
        this.ctx = ctx;
        this.handler = handler;
        this.host = host;
        this.pill = root.findViewById(R.id.nowPlayingPill);
        this.ring = root.findViewById(R.id.nowPlayingRing);
        this.artView = root.findViewById(R.id.nowPlayingArt);
        this.titleView = root.findViewById(R.id.nowPlayingTitle);
        this.controlsWrap = root.findViewById(R.id.nowPlayingControls);
        this.btnPrev = root.findViewById(R.id.btnMediaPrev);
        this.btnPlayPause = root.findViewById(R.id.btnMediaPlayPause);
        this.btnNext = root.findViewById(R.id.btnMediaNext);
        this.listenerComponent = new ComponentName(ctx, NowPlayingListener.class);
        this.manager = ctx.getSystemService(MediaSessionManager.class);
        this.density = ctx.getResources().getDisplayMetrics().density;
        wireViews();
    }

    private void wireViews() {
        artView.setClipToOutline(true);
        artView.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });

        View.OnFocusChangeListener focusWatcher = (v, hasFocus) -> {
            pill.removeCallbacks(syncControls);
            pill.post(syncControls);
        };
        pill.setOnFocusChangeListener(focusWatcher);
        btnPrev.setOnFocusChangeListener(focusWatcher);
        btnPlayPause.setOnFocusChangeListener(focusWatcher);
        btnNext.setOnFocusChangeListener(focusWatcher);

        pill.setOnClickListener(v -> openActiveApp());

        pill.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_LEFT) return true;
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                host.focusDockFromPill();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                controlsWrap.setVisibility(View.VISIBLE);
                (canPrev ? btnPrev : btnPlayPause).requestFocus();
                return true;
            }
            return false;
        });

        View.OnKeyListener ctrlKeys = (v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) return true;
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                host.focusDockFromPill();
                return true;
            }
            int id = v.getId();
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                if (id == R.id.btnMediaPrev || (id == R.id.btnMediaPlayPause && !canPrev)) {
                    pill.requestFocus();
                    return true;
                }
                if (id == R.id.btnMediaNext) {
                    btnPlayPause.requestFocus();
                    return true;
                }
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (id == R.id.btnMediaNext || (id == R.id.btnMediaPlayPause && !canNext)) {
                    View right = host.nextRightView();
                    if (right != null) {
                        right.requestFocus();
                        return true;
                    }
                }
                if (id == R.id.btnMediaPrev) {
                    btnPlayPause.requestFocus();
                    return true;
                }
            }
            return false;
        };
        btnPrev.setOnKeyListener(ctrlKeys);
        btnPlayPause.setOnKeyListener(ctrlKeys);
        btnNext.setOnKeyListener(ctrlKeys);

        btnPrev.setOnClickListener(v -> {
            if (active != null) active.getTransportControls().skipToPrevious();
        });
        btnPlayPause.setOnClickListener(v -> togglePlayPause());
        btnNext.setOnClickListener(v -> {
            if (active != null) active.getTransportControls().skipToNext();
        });
    }

    View pillView() {
        return pill;
    }

    /** Moves focus from a neighbour on the right into the rightmost visible control. */
    boolean focusFromRight() {
        if (pill.getVisibility() != View.VISIBLE) return false;
        controlsWrap.setVisibility(View.VISIBLE);
        (canNext ? btnNext : btnPlayPause).requestFocus();
        return true;
    }

    void start() {
        if (resumed || manager == null) return;
        resumed = true;
        try {
            manager.addOnActiveSessionsChangedListener(sessionsListener, listenerComponent);
            syncSessions(manager.getActiveSessions(listenerComponent));
        } catch (SecurityException ignored) {
            // NotificationListenerService permission not granted yet via ADB.
            resumed = false;
            pill.setVisibility(View.GONE);
        }
    }

    void stop() {
        resumed = false;
        handler.removeCallbacks(progressTick);
        handler.removeCallbacks(renderTask);
        pill.removeCallbacks(syncControls);
        if (manager != null) {
            try {
                manager.removeOnActiveSessionsChangedListener(sessionsListener);
            } catch (Exception ignored) {
            }
        }
        clearSessions();
        active = null;
    }

    boolean onMediaKey(KeyEvent event) {
        if (active == null || pill.getVisibility() != View.VISIBLE) return false;
        int code = event.getKeyCode();
        if (code != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                && code != KeyEvent.KEYCODE_MEDIA_PLAY
                && code != KeyEvent.KEYCODE_MEDIA_PAUSE
                && code != KeyEvent.KEYCODE_MEDIA_NEXT
                && code != KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
            return false;
        }
        if (event.getAction() != KeyEvent.ACTION_DOWN || event.getRepeatCount() != 0) return true;
        if (code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
            togglePlayPause();
        } else if (code == KeyEvent.KEYCODE_MEDIA_PLAY) {
            active.getTransportControls().play();
        } else if (code == KeyEvent.KEYCODE_MEDIA_PAUSE) {
            active.getTransportControls().pause();
        } else if (code == KeyEvent.KEYCODE_MEDIA_NEXT && canNext) {
            active.getTransportControls().skipToNext();
        } else if (code == KeyEvent.KEYCODE_MEDIA_PREVIOUS && canPrev) {
            active.getTransportControls().skipToPrevious();
        }
        return true;
    }

    private void syncSessions(List<MediaController> controllers) {
        List<MediaController> current = controllers == null ? new ArrayList<>() : controllers;
        Map<MediaSession.Token, MediaController> nextMap = new HashMap<>();
        for (MediaController c : current) {
            nextMap.put(c.getSessionToken(), c);
        }
        List<MediaSession.Token> removed = new ArrayList<>();
        for (MediaSession.Token token : sessions.keySet()) {
            if (!nextMap.containsKey(token)) removed.add(token);
        }
        for (MediaSession.Token token : removed) {
            SessionEntry entry = sessions.remove(token);
            if (entry != null) unregisterSafe(entry);
        }
        for (MediaController c : current) {
            MediaSession.Token token = c.getSessionToken();
            if (!sessions.containsKey(token)) {
                MediaController.Callback cb = new MediaController.Callback() {
                    @Override
                    public void onPlaybackStateChanged(PlaybackState state) {
                        scheduleRender();
                    }

                    @Override
                    public void onMetadataChanged(MediaMetadata metadata) {
                        scheduleRender();
                    }

                    @Override
                    public void onSessionDestroyed() {
                        handler.post(() -> {
                            sessions.remove(token);
                            scheduleRender();
                        });
                    }
                };
                sessions.put(token, new SessionEntry(c, cb));
                try {
                    c.registerCallback(cb);
                } catch (Exception ignored) {
                }
            }
        }
        pickActive();
        handler.removeCallbacks(renderTask);
        render();
    }

    private void clearSessions() {
        for (SessionEntry entry : sessions.values()) unregisterSafe(entry);
        sessions.clear();
    }

    private static void unregisterSafe(SessionEntry entry) {
        try {
            entry.controller.unregisterCallback(entry.callback);
        } catch (Exception ignored) {
        }
    }

    private void scheduleRender() {
        handler.removeCallbacks(renderTask);
        handler.postDelayed(renderTask, COALESCE_MS);
    }

    private void pickActive() {
        MediaController picked = null;
        for (SessionEntry entry : sessions.values()) {
            PlaybackState st = entry.controller.getPlaybackState();
            int s = st != null ? st.getState() : PlaybackState.STATE_NONE;
            if (s == PlaybackState.STATE_PLAYING) {
                picked = entry.controller;
                break;
            }
            if (picked == null && (s == PlaybackState.STATE_PAUSED || s == PlaybackState.STATE_BUFFERING)) {
                picked = entry.controller;
            }
        }
        active = picked;
    }

    private void render() {
        handler.removeCallbacks(progressTick);
        pickActive();
        PlaybackState state = active != null ? active.getPlaybackState() : null;
        int st = state != null ? state.getState() : PlaybackState.STATE_NONE;
        if (st != PlaybackState.STATE_PLAYING
                && st != PlaybackState.STATE_PAUSED
                && st != PlaybackState.STATE_BUFFERING) {
            lastTrackKey = "";
            hasArt = false;
            pill.setVisibility(View.GONE);
            return;
        }
        boolean isPlaying = st == PlaybackState.STATE_PLAYING;
        long actions = state.getActions();
        canPrev = (actions & PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0;
        canNext = (actions & PlaybackState.ACTION_SKIP_TO_NEXT) != 0;
        if (!canPrev && btnPrev.isFocused()) btnPlayPause.requestFocus();
        if (!canNext && btnNext.isFocused()) btnPlayPause.requestFocus();
        btnPrev.setVisibility(canPrev ? View.VISIBLE : View.GONE);
        btnNext.setVisibility(canNext ? View.VISIBLE : View.GONE);

        MediaMetadata meta = active.getMetadata();
        CharSequence title = null;
        if (meta != null) {
            title = meta.getText(MediaMetadata.METADATA_KEY_TITLE);
            if (title == null || title.length() == 0) {
                title = meta.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
            }
        }
        String pkg = active.getPackageName();
        if (title == null || title.length() == 0) title = pkg;
        String trackKey = pkg + "|" + title;
        boolean newTrack = !trackKey.equals(lastTrackKey);
        if (newTrack) {
            lastTrackKey = trackKey;
            hasArt = false;
            titleView.setText(title);
            titleView.setSelected(true);
        }
        if (newTrack || !hasArt) {
            Bitmap realArt = null;
            if (meta != null) {
                realArt = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (realArt == null) realArt = meta.getBitmap(MediaMetadata.METADATA_KEY_ART);
            }
            if (realArt != null) {
                hasArt = true;
                artView.setImageBitmap(realArt);
            } else if (newTrack) {
                Bitmap fallback = meta != null ? meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON) : null;
                if (fallback != null) {
                    artView.setImageBitmap(fallback);
                } else {
                    try {
                        artView.setImageDrawable(ctx.getPackageManager().getApplicationIcon(pkg));
                    } catch (PackageManager.NameNotFoundException e) {
                        artView.setImageDrawable(null);
                    }
                }
            }
        }

        btnPlayPause.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play);
        boolean wasHidden = pill.getVisibility() != View.VISIBLE;
        if (wasHidden) pill.setVisibility(View.VISIBLE);
        applyLayout(hasAnyFocus());
        if (wasHidden || availableHeaderDp() == Integer.MAX_VALUE) pill.post(syncControls);
        updateRing();
        if (resumed && isPlaying) {
            handler.postDelayed(progressTick, PROGRESS_MS);
        }
    }

    private void updateRing() {
        if (active == null) return;
        PlaybackState state = active.getPlaybackState();
        MediaMetadata meta = active.getMetadata();
        if (state == null || meta == null) {
            ring.setProgress(0f, false);
            return;
        }
        boolean isPlaying = state.getState() == PlaybackState.STATE_PLAYING;
        long duration = meta.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (duration <= 0L) {
            ring.setProgress(isPlaying ? 1f : 0f, isPlaying);
            return;
        }
        long pos = state.getPosition();
        if (isPlaying && state.getLastPositionUpdateTime() > 0L) {
            long delta = SystemClock.elapsedRealtime() - state.getLastPositionUpdateTime();
            pos += (long) (delta * state.getPlaybackSpeed());
        }
        ring.setProgress((float) pos / (float) duration, isPlaying);
    }

    private void togglePlayPause() {
        if (active == null) return;
        PlaybackState st = active.getPlaybackState();
        if (st != null && st.getState() == PlaybackState.STATE_PLAYING) {
            active.getTransportControls().pause();
        } else {
            active.getTransportControls().play();
        }
    }

    private void openActiveApp() {
        if (active == null) return;
        try {
            PendingIntent pi = active.getSessionActivity();
            if (pi != null) {
                pi.send();
                return;
            }
        } catch (Exception ignored) {
        }
        String pkg = active.getPackageName();
        if (pkg == null || pkg.isEmpty()) return;
        PackageManager pm = ctx.getPackageManager();
        Intent launch = pm.getLaunchIntentForPackage(pkg);
        if (launch == null) launch = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (launch != null) {
            launch.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            try {
                ctx.startActivity(launch);
            } catch (Exception ignored) {
            }
        }
    }

    private boolean hasAnyFocus() {
        return pill.isFocused()
                || btnPrev.isFocused()
                || btnPlayPause.isFocused()
                || btnNext.isFocused();
    }
}
