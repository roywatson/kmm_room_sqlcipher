# Applied automatically to every app that uses this library and runs R8.

# SQLCipher for Android calls back into these classes from JNI.
-keep class net.zetetic.database.** { *; }
