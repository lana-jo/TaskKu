# TaskKu tidak memakai reflection pada model datanya, jadi aturan di sini
# seminimal mungkin: hanya yang dibutuhkan library dan serialisasi.

# kotlinx.serialization: serializer dihasilkan compiler, tapi nama kelas model
# dipakai saat memilih serializer. Simpan nama kelas @Serializable.
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    *** Companion;
}
-keepclasseswithmembers class ** {
    kotlinx.serialization.KSerializer serializer(...);
}

# SQLDelight: kode generator memakai nama tabel/query yang stabil.
-keep class com.taskku.db.** { *; }

# Menyimpan nomor baris agar stack trace dari lapangan tetap bisa dibaca.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
