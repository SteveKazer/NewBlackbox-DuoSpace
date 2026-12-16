package top.niunaijun.blackbox.entity.location;

import android.os.Parcel;
import android.os.Parcelable;

/** 伪造的 WiFi 热点信息（供 getScanResults / getConnectionInfo 使用） */
public class BWiFi implements Parcelable {
    public String bssid;      // AP MAC，如 "ac:62:5a:82:65:c4"
    public String ssid;       // 热点名
    public int level;         // 信号强度 dBm（负值，如 -55）
    public int frequency;     // 频率 MHz（2412/5180 等）
    public int capabilities;  // 加密能力位掩码

    public BWiFi() {}

    public BWiFi(String bssid, String ssid, int level, int frequency) {
        this.bssid = bssid;
        this.ssid = ssid;
        this.level = level;
        this.frequency = frequency;
    }

    protected BWiFi(Parcel in) {
        bssid = in.readString();
        ssid = in.readString();
        level = in.readInt();
        frequency = in.readInt();
        capabilities = in.readInt();
    }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeString(bssid);
        dest.writeString(ssid);
        dest.writeInt(level);
        dest.writeInt(frequency);
        dest.writeInt(capabilities);
    }

    @Override
    public int describeContents() {
        return 0;
    }

    public static final Creator<BWiFi> CREATOR = new Creator<BWiFi>() {
        @Override
        public BWiFi createFromParcel(Parcel source) {
            return new BWiFi(source);
        }

        @Override
        public BWiFi[] newArray(int size) {
            return new BWiFi[size];
        }
    };
}
