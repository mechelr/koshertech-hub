package android.os;
/** Compile-time stand-in for Android's system update service (the real one is in the phone's system). */
public class UpdateEngine {
    public static final class UpdateStatusConstants {
        public static final int IDLE = 0, CHECKING_FOR_UPDATE = 1, UPDATE_AVAILABLE = 2, DOWNLOADING = 3,
            VERIFYING = 4, FINALIZING = 5, UPDATED_NEED_REBOOT = 6, REPORTING_ERROR_EVENT = 7,
            ATTEMPTING_ROLLBACK = 8, DISABLED = 9;
    }
    public UpdateEngine() { throw new RuntimeException("stub"); }
    public boolean bind(UpdateEngineCallback callback) { throw new RuntimeException("stub"); }
    public void applyPayload(String url, long offset, long size, String[] headerKeyValuePairs) { throw new RuntimeException("stub"); }
    public void cancel() { throw new RuntimeException("stub"); }
    public void resetStatus() { throw new RuntimeException("stub"); }
    public boolean unbind() { throw new RuntimeException("stub"); }
}
