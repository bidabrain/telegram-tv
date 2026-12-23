# TDLib's native code creates TdApi objects and calls Client by class/field name through JNI.
-keep class org.drinkless.tdlib.** { *; }
-dontwarn org.drinkless.tdlib.**
