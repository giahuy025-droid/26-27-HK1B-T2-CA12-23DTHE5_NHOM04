package karaoke;

/**
 * Giao thức điều khiển TCP (mỗi lệnh là một dòng văn bản UTF-8).
 *
 * Client -> Server:
 *   JOIN <tên> [roomId]
 *   SONGS
 *   PICK <số thứ tự>
 *   READY <số thứ tự>
 *   PAUSE | RESUME | STOP | LEAVE
 *
 * Server -> Client:
 *   JOINED <userId> <roomId> <token>
 *   SONGLIST <id>|<tên>;<id>|<tên>...
 *   USERS <a,b,c>
 *   NOW <tên bài> | PAUSED <tên bài> | RESUMED <tên bài>
 *   SONGDATA <idx> <size> | STARTAT <idx> <epochMs>
 *   ERR <nội dung>
 *
 * Sau khi nhận JOINED, Client gửi 1 gói UDP rỗng (chỉ có header 16 byte)
 * mang đúng roomId, userId, token để Server ghi nhận địa chỉ UDP hợp lệ.
 */
public final class Protocol {
    public static final int TCP_PORT = 5001;
    public static final int FILE_PORT = 5002;
    /** userId dành riêng cho nhạc nền. */
    public static final short MUSIC_ID = 0;
    /** roomId mặc định khi chưa chia nhiều phòng. */
    public static final short DEFAULT_ROOM_ID = 1;

    private Protocol() {}
}
