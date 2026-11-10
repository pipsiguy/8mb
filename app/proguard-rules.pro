# Compose and Media3 ship their own consumer rules, so nothing is kept wholesale
# here. v1 kept all of androidx.compose and androidx.media3, which is what made
# the APK 8 MB.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
