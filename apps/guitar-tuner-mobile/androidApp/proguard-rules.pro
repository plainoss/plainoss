# Release shrinking with R8. Libraries ship their own keep rules; these cover the rest.

# Keep line numbers in crash reports; Play deobfuscates them with the uploaded mapping file.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
