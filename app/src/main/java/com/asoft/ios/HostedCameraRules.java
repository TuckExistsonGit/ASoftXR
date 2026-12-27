package com.asoft.ios;

/**
 * When the phone's camera is open for iOS: only while an iOS app streams from it and this app's screen is in front. Android's
 * permission is asked for when iOS first opens a camera, once a run of this app; refused, iOS is told at once and gets no picture.
 * No Android here (HostedCamera does what Acts says); every call comes on one thread.
 */
final class HostedCameraRules {
    interface Acts {
        /** Android's permission is there now. */
        boolean permitted();

        /** Show Android's question; its answer comes to answered(). */
        void ask();

        void open(HostedCameraWire.Request r);

        /** The camera is closed and its last picture forgotten when this returns. */
        void close();

        /** To the engine: running, or stopped (@errno 0: as asked). */
        void state(int errno, boolean running);
    }

    private final Acts acts;
    /** What iOS streams or waits for, null: nothing. */
    private HostedCameraWire.Request want;
    private boolean front, open, asking;
    /** The user said no, in this run of the app: not asked again at iOS's every try. */
    private boolean refused;

    HostedCameraRules(Acts acts, boolean refusedBefore) {
        this.acts = acts;
        refused = refusedBefore;
    }

    boolean refused() {
        return refused;
    }

    void start(HostedCameraWire.Request r) {
        shut();
        want = null;
        if (r == null || r.role != HostedCameraWire.WIDE && r.role != HostedCameraWire.FRONT) {
            acts.state(HostedCameraWire.ENODEV, false);
        } else if (!front) {
            acts.state(HostedCameraWire.EBUSY, false);
        } else if (acts.permitted()) {
            want = r;
            open = true;
            acts.open(r);
        } else if (refused) {
            acts.state(HostedCameraWire.EACCES, false);
        } else {
            want = r;                       // iOS shows black until the user has answered
            if (!asking) {
                asking = true;
                acts.ask();
            }
        }
    }

    void stop() {
        want = null;
        shut();
        acts.state(0, false);
    }

    /** The user's answer; @granted null: the question went away without one (it is asked again at iOS's next try). */
    void answered(Boolean granted) {
        asking = false;
        if (Boolean.FALSE.equals(granted)) {
            refused = true;
        } else if (granted != null) {
            refused = false;
        }
        HostedCameraWire.Request r = want;
        if (r == null || open) {
            return;
        }
        if (Boolean.TRUE.equals(granted) && front) {
            open = true;
            acts.open(r);
        } else {
            want = null;
            acts.state(HostedCameraWire.EACCES, false);
        }
    }

    /** The camera runs. */
    void running() {
        if (open) {
            acts.state(0, true);
        }
    }

    /** The camera could not be opened or was taken away (another app, Android's own switch). iOS's plug-in tries again by itself. */
    void ended(int errno) {
        if (open) {
            shut();
            want = null;
            acts.state(errno, false);
        }
    }

    /** This app's screen came in front, or left it, the run goes down, or the engine went away: the camera never outlives it. */
    void front(boolean now) {
        front = now;
        if (!now) {
            want = null;
            shut();
        }
    }

    private void shut() {
        if (open) {
            open = false;
            acts.close();
        }
    }
}
