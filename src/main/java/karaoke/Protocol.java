package karaoke;

/**
 * Giao thức điều khiển TCP (mỗi lệnh là một dòng văn bản UTF-8).
 *
 * Client -> Server:  ROOMS | CREATE <phòng> [mật khẩu] | JOIN <phòng> <tên> [mật khẩu] | SONGS | PICK <idx> | READY <idx> | PAUSE | RESUME | STOP | LEAVE
 * Server -> Client:  ROOMLIST <phòng>|<số người>|<0|1>;... | CREATED <phòng> | JOINED <id> <token> <phòng> | SONGLIST <id>|<tên>;... | USERS <a,b,c> | LOAD <idx> <bytes> <tên> | START <idx> <offsetMs> | NOW <tên> | PAUSED <tên> | RESUMED <tên> | ERR <nội dung>
 *
 * Nhạc nền được tải trước qua cổng TCP FILE_PORT (5002): gửi "GET <phòng> <idx>", đồng bộ phát bằng START <idx> <offsetMs>.
 * Sau khi nhận JOINED, Client gửi 1 gói UDP rỗng (kèm userId + token) để Server xác thực và ghi nhận địa chỉ UDP.
 **/
public final class Protocol {
    public static final int TCP_PORT = 5001;
    public static final int FILE_PORT = 5002;
    /** userId dành riêng cho nhạc nền. */
    public static final short MUSIC_ID = 0;
    /** roomId mặc định khi chưa chia nhiều phòng. */
    public static final short DEFAULT_ROOM_ID = 1;

    public static final String CMD_ONLINE_SEARCH = "ONLINE_SEARCH";
    public static final String CMD_ONLINE_ADD    = "ONLINE_ADD";
    public static final String RES_ONLINE_START  = "ONLINE_RES_START";
    public static final String RES_ONLINE_ITEM   = "ONLINE_ITEM";
    public static final String RES_ONLINE_END    = "ONLINE_RES_END";
    public static final String RES_ONLINE_STATUS = "ONLINE_STATUS";
    public static final String RES_ONLINE_ERR    = "ONLINE_ERR";
    public static final String RES_VIDEO         = "VIDEO";

    public static final String CMD_REGISTER      = "REGISTER";
    public static final String CMD_LOGIN         = "LOGIN";
    public static final String CMD_FRIENDS       = "FRIENDS";
    public static final String CMD_FRIEND_ADD    = "FRIEND_ADD";
    public static final String CMD_FRIEND_REMOVE = "FRIEND_REMOVE";
    public static final String CMD_HISTORY       = "HISTORY";
    public static final String CMD_SCORE_ADD     = "SCORE_ADD";

    private Protocol() {}
}
