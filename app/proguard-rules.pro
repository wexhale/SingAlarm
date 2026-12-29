# Keep readable stack trace line numbers for crash deobfuscation with mapping.txt
# while hiding local build machine source paths.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Standard Java Serializable hooks only.
# Do NOT keep all `!static !transient <fields>` for every Serializable class, because Kotlin
# Lambda and BaseContinuationImpl implement Serializable and would leak/pin thousands of fields.
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}

# Keep class names and fields of app Serializable models so persisted/Bundle serialization stays stable
-keep class com.singalarm.data.Alarm { *; }
-keep class com.singalarm.ui.RingRequest { *; }

# Keep app enum names and constants:
# - LaunchStyle.name is persisted in SharedPreferences
# - DiagnosticLevel / DiagnosticIssueTag / OemFamily / PermissionGrantState are formatted into diagnostic logs
# - UI enums are saved/restored across process death via rememberSaveable
-keep enum com.singalarm.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
    <fields>;
}
