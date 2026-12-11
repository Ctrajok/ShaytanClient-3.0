package ctr.Shaytan.protect;


import ctr.Shaytan.manager.Manager;
import ctr.Shaytan.protect.loader.NativeProfile;

public class NativeHelper {
    public static void setProfile() {
        Manager.USER_PROFILE = new UserProfile(
                "ShaytanUser",
                "Deleoper",
                "09.11.2025"
        );
    }
}
