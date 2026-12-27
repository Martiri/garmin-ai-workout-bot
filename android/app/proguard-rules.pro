# Garmin AI Coach Proguard Rules
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

-keep class androidx.health.connect.** { *; }
-keep class dev.chrisbanes.haze.** { *; }

-keep class it.franco.garmincoach.sync.MorningDriveSyncWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class it.franco.garmincoach.data.** { *; }
-keep class it.franco.garmincoach.sync.** { *; }
