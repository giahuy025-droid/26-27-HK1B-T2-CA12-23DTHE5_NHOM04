package karaoke;

/**
 * Giao thức điều khiển TCP (mỗi lệnh là một dòng văn bản UTF-8).
 *
 * Client -> Server:  JOIN <tên> | SONGS | PICK <số thứ tự> | PAUSE | RESUME | STOP | LEAVE
 * Server -> Client:  JOINED <id> | SONGLIST <id>|<tên>;<id>|<tên>... | USERS <a,b,c> | NOW <tên bài> | PAUSED <tên bài> | RESUMED <tên bài> | ERR <nội dung>
 *
 * Sau khi nhận JOINED, Client gửi 1 gói UDP rỗng (chỉ có header) để Server biết địa chỉ UDP của mình.
 **/
public final class Protocol {
    public static final int TCP_PORT = 5001;
    // userId dành riêng cho nhạc nền. */
    public static final short MUSIC_ID = 0;

    private Protocol() {}
}
