import android.os.IBinder;
import android.os.SystemClock;

/** Root-only one-shot power notification, without injecting touch/key events. */
public final class WakeScreen {
    public static void main(String[] args) {
        try {
            IBinder service = (IBinder) Class.forName("android.os.ServiceManager")
                .getMethod("getService", String.class).invoke(null, "power");
            Object manager = Class.forName("android.os.IPowerManager$Stub")
                .getMethod("asInterface", IBinder.class).invoke(null, service);
            Class.forName("android.os.IPowerManager")
                .getMethod("userActivity", long.class, boolean.class)
                .invoke(manager, SystemClock.uptimeMillis(), false);
            System.out.println("Power userActivity sent; no touch/key event injected");
        } catch (Exception error) {
            error.printStackTrace();
            System.exit(1);
        }
    }
}
