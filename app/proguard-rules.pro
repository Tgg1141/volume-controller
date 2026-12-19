# Keep Android manifest components intact under R8 minification.
-keep public class com.tgg.volumecontroller.MainActivity
-keep public class com.tgg.volumecontroller.FloatingVolumeService
-keep public class com.tgg.volumecontroller.VolumeTileService
-keep public class com.tgg.volumecontroller.BootReceiver
-keep class com.tgg.volumecontroller.NativeBridge { *; }
