package karaoke;

import javax.imageio.ImageIO;
import javax.sound.sampled.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.plaf.basic.BasicSliderUI;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.font.GlyphVector;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Giao diện đồ họa Java Swing Dark Neon Studio cho Karaoke Client.
 */
@SuppressWarnings("serial")
public final class KaraokeClientUI extends JFrame {

    // Bảng màu Dark Neon Studio
    private static final Color BG_DARK = new Color(11, 13, 21);
    private static final Color BG_DARK_END = new Color(21, 14, 36);
    private static final Color BG_CARD = new Color(20, 24, 38);
    private static final Color BG_CARD_ALT = new Color(30, 36, 56);
    private static final Color BG_INNER = new Color(14, 17, 28);
    private static final Color BORDER_SUBTLE = new Color(255, 255, 255, 18);
    private static final Color BORDER_INPUT = new Color(56, 65, 98);
    private static final Color ACCENT_PINK = new Color(255, 46, 147);
    private static final Color ACCENT_CYAN = new Color(0, 229, 255);
    private static final Color ACCENT_PURPLE = new Color(152, 72, 255);
    private static final Color ACCENT_GREEN = new Color(46, 213, 115);
    private static final Color ACCENT_RED = new Color(255, 71, 87);
    private static final Color ACCENT_ORANGE = new Color(255, 168, 48);
    private static final Color TEXT_PRIMARY = new Color(242, 245, 255);
    private static final Color TEXT_SECONDARY = new Color(188, 198, 222);
    private static final Color TEXT_MUTED = new Color(138, 149, 178);

    private static final String DEFAULT_SONG_TITLE = "Chưa có bài hát";

    // Giữ nguyên 4 ô nhập liệu để logic kết nối hiện tại hoạt động nguyên vẹn
    private final JTextField hostField = createStyledField("127.0.0.1", 16);
    private final JTextField nameField = createStyledField("Singer", 16);
    private final JTextField roomField = createStyledField("default", 16);
    private final JPasswordField passField = createStyledPasswordField(16);

    // Thanh điều hướng trên cùng
    private final NeonButton roomsBtn = new NeonButton("Phòng", BG_CARD_ALT, new VectorIcon(VectorIcon.Type.DOOR, 14, TEXT_PRIMARY));
    private final NeonButton createRoomBtn = new NeonButton("+ Tạo phòng", ACCENT_CYAN);
    private final NeonButton connectBtn = new NeonButton("KẾT NỐI", ACCENT_PINK);
    private final NeonButton accountBtn = new NeonButton("Tài khoản", BG_CARD_ALT, new VectorIcon(VectorIcon.Type.USER, 14, TEXT_SECONDARY));
    private final NeonButton friendsBtn = new NeonButton("Bạn bè", BG_CARD_ALT, new VectorIcon(VectorIcon.Type.USERS, 14, TEXT_SECONDARY));
    private final StatusDot statusDot = new StatusDot(ACCENT_RED);
    private final JLabel statusLabel = new JLabel("Ngoại tuyến");

    // Dữ liệu ca sĩ & danh sách bài hát
    private final DefaultListModel<String> usersModel = new DefaultListModel<>();
    private final CountBadge usersCountBadge = new CountBadge("0", ACCENT_CYAN);
    private final JPanel singersStripPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));

    private final DefaultListModel<String> songsModel = new DefaultListModel<>();
    private final List<Integer> songIds = new ArrayList<>();
    private final List<SongEntry> librarySongs = new ArrayList<>();
    private final List<QueueEntry> upNextQueue = new ArrayList<>();

    private final CountBadge queueCountBadge = new CountBadge("0", ACCENT_CYAN);
    private final JPanel queueListPanel = new ScrollableListPanel();
    private final CountBadge libraryCountBadge = new CountBadge("0", ACCENT_PINK);
    private final JPanel libraryListPanel = new ScrollableListPanel();
    private final CardLayout libraryCardLayout = new CardLayout();
    private final JPanel libraryCards = new JPanel(libraryCardLayout);
    private final NeonButton btnTabLocal = new NeonButton("Có sẵn", ACCENT_PINK);
    private final NeonButton btnTabOnline = new NeonButton("Tìm Online", BG_CARD_ALT);
    private final JTextField txtSearchOnline = createStyledField("", 14);
    private final NeonButton btnSearchOnline = new NeonButton("Tìm", ACCENT_CYAN);
    private final DefaultListModel<OnlineSongItem> onlineModel = new DefaultListModel<>();
    private final JList<OnlineSongItem> onlineList = new JList<>(onlineModel);
    private final JLabel lblOnlineStatus = new JLabel("Nhập tên bài hát để tìm");

    // Sân khấu chính giữa
    private final JLabel netStatsLabel = new JLabel("Loss: 0.0%  |  Jitter: 0 ms  |  Buffer: 0", SwingConstants.CENTER) {
        @Override
        public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            return new Dimension(d.width + 28, d.height);
        }
    };
    private final JLabel nowPlayingTitle = new JLabel(DEFAULT_SONG_TITLE, SwingConstants.CENTER);
    private final LyricsPanel lyricsPanel = new LyricsPanel();
    private final VisualizerPanel visualizer = new VisualizerPanel();
    private final JTextArea logArea = new JTextArea();

    // Thanh điều khiển phía dưới
    private final NeonButton pauseBtn = new NeonButton("Tạm dừng", BG_CARD_ALT, new VectorIcon(VectorIcon.Type.PAUSE, 13, TEXT_PRIMARY));
    private final NeonButton resumeBtn = new NeonButton("Tiếp tục", BG_CARD_ALT, new VectorIcon(VectorIcon.Type.PLAY, 13, TEXT_PRIMARY));
    private final NeonButton stopBtn = new NeonButton("Dừng", ACCENT_RED, new VectorIcon(VectorIcon.Type.STOP, 12, Color.WHITE));
    private final NeonButton recordBtn = new NeonButton("Ghi âm", BG_CARD_ALT, new VectorIcon(VectorIcon.Type.RECORD, 13, ACCENT_RED));
    private final NeonButton micBtn = new NeonButton("Mic: BẬT", ACCENT_GREEN, new VectorIcon(VectorIcon.Type.MIC, 14, Color.WHITE));
    private final NeonButton micConfigBtn = new NeonButton("...", BG_CARD_ALT);
    private final JSlider musicSlider = new JSlider(0, 100, 45);
    private final JLabel musicValueLabel = new JLabel("45%");
    private final JSlider vocalSlider = new JSlider(0, 100, 100);
    private final JLabel vocalValueLabel = new JLabel("100%");
    private final JSlider outputSlider = new JSlider(0, 150, 100);
    private final JLabel outputValueLabel = new JLabel("100%");

    // Trạng thái mạng & âm thanh (giữ nguyên logic gốc)
    private Socket tcp;
    private PrintWriter out;
    private DatagramSocket udp;
    private InetAddress serverAddr;
    private TargetDataLine mic;
    private SourceDataLine speaker;

    private short clientId = -1;
    private volatile int sessionToken = 0;
    private volatile String currentRoom = "default";
    private volatile String currentHost;
    private volatile String loggedInAccount = null;

    // Theo dõi điểm hát theo năng lượng giọng nói từ micro trong suốt bài hát
    private final Object scoreLock = new Object();
    private long singTotalFrames = 0;
    private long singActiveFrames = 0;
    private double singAvgAmpSum = 0;
    private String scoringSongTitle = "";
    private final AtomicBoolean connected = new AtomicBoolean(false);
    private final AtomicBoolean micOn = new AtomicBoolean(true);
    private final JitterBuffer jitterBuffer = new JitterBuffer();
    private volatile List<LrcParser.LrcLine> currentLyrics = Collections.emptyList();
    private volatile long songStartMs = 0;
    private volatile long pausedElapsedMs = 0;
    private volatile boolean songPaused = false;
    private volatile byte[] localMusicPcm;
    private volatile int localSongIdx = -1;
    private volatile int localPosBytes = 0;
    private final AtomicBoolean localPlaying = new AtomicBoolean(false);
    private volatile WavRecorder recorder;
    private volatile float musicVolume = 0.45f;
    private volatile float vocalVolume = 1.0f;
    private volatile float outputVolume = 1.0f;
    private volatile float micGain = 1.5f;
    private volatile Mixer.Info selectedMicMixer = null;
    private final java.util.concurrent.BlockingQueue<byte[]> localMicRecordQueue = new java.util.concurrent.ArrayBlockingQueue<>(8);

    // Số thứ tự tải trước nhạc nền để tránh gói tải cũ ghi đè bài mới
    private final AtomicInteger loadRequestSeq = new AtomicInteger(0);

    // Dữ liệu lời bài hát (.lrc) và ảnh nền khung LYRICS đồng bộ theo thời gian thực
    private static final Pattern LRC_TIME_PATTERN = Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:\\.(\\d{1,3}))?\\]");
    private final List<LyricLine> currentLyrics = new ArrayList<>();
    private volatile long firstLyricMs = -1L;
    private volatile long lyricsOffsetMs = 0L;
    private volatile int activeLyricsSongIdx = -1;
    private volatile String activeSongTitle = "";
    private volatile boolean songActive = false;
    private final AtomicInteger bgLoadSeq = new AtomicInteger(0);
    private volatile boolean bgLoadedLocally = false;

    public KaraokeClientUI() {
        super("KARAOKE LIVE - NHÓM 04");
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setSize(1180, 720);
        setMinimumSize(new Dimension(980, 620));
        setLocationRelativeTo(null);

        initLayout();
        initListeners();
        setControlsEnabled(false);
        rebuildSingersStrip();
        rebuildQueueUI();
        rebuildLibraryUI();
    }

    private void initLayout() {
        JPanel root = new JPanel(new BorderLayout(14, 14)) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                GradientPaint gp = new GradientPaint(0, 0, BG_DARK, getWidth(), getHeight(), BG_DARK_END);
                g2.setPaint(gp);
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.dispose();
            }
        };
        root.setBorder(new EmptyBorder(14, 16, 14, 16));
        setContentPane(root);

        root.add(buildTopBar(), BorderLayout.NORTH);
        root.add(buildLeftSidebar(), BorderLayout.WEST);
        root.add(buildCenterStage(), BorderLayout.CENTER);
        root.add(buildBottomBar(), BorderLayout.SOUTH);
    }

    private JComponent buildTopBar() {
        RoundedPanel topBar = new RoundedPanel(18, BG_CARD);
        topBar.setLayout(new BorderLayout(0, 10));
        topBar.setBorder(new EmptyBorder(12, 16, 10, 16));

        // Hàng 1: Logo bên trái + Các nút điều hướng & trạng thái bên phải
        JPanel headerRow = new JPanel(new BorderLayout(12, 0));
        headerRow.setOpaque(false);

        JPanel brandPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 12, 0));
        brandPanel.setOpaque(false);
        brandPanel.add(new LogoBadgePanel());

        JPanel brandTexts = new JPanel();
        brandTexts.setLayout(new BoxLayout(brandTexts, BoxLayout.Y_AXIS));
        brandTexts.setOpaque(false);
        JLabel brandTitle = new JLabel("KARAOKE LIVE");
        brandTitle.setFont(new Font("Segoe UI", Font.BOLD, 18));
        brandTitle.setForeground(ACCENT_PINK);
        brandTitle.setBorder(new EmptyBorder(0, 0, 0, 8));
        JLabel brandSub = new JLabel("NHÓM 04 / STUDIO");
        brandSub.setFont(new Font("Segoe UI", Font.BOLD, 10));
        brandSub.setForeground(TEXT_MUTED);
        brandSub.setBorder(new EmptyBorder(0, 0, 0, 8));
        brandTexts.add(brandTitle);
        brandTexts.add(Box.createVerticalStrut(1));
        brandTexts.add(brandSub);
        brandPanel.add(brandTexts);
        headerRow.add(brandPanel, BorderLayout.WEST);

        JPanel actionsRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
        actionsRow.setOpaque(false);

        createRoomBtn.setForeground(new Color(10, 18, 28));
        actionsRow.add(roomsBtn);
        actionsRow.add(createRoomBtn);
        actionsRow.add(connectBtn);
        actionsRow.add(accountBtn);
        actionsRow.add(friendsBtn);

        RoundedPanel statusPill = new RoundedPanel(18, BG_INNER, new Color(255, 255, 255, 24));
        statusPill.setLayout(new FlowLayout(FlowLayout.CENTER, 7, 5));
        statusPill.setBorder(new EmptyBorder(1, 10, 1, 12));
        statusLabel.setForeground(TEXT_MUTED);
        statusLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
        statusLabel.setBorder(new EmptyBorder(0, 0, 0, 4));
        statusPill.add(statusDot);
        statusPill.add(statusLabel);
        actionsRow.add(statusPill);

        headerRow.add(actionsRow, BorderLayout.EAST);
        topBar.add(headerRow, BorderLayout.NORTH);

        // Hàng 2: Dải CA SĨ TRONG PHÒNG gọn gàng ngay phía dưới hàng nút
        JPanel singersBar = new JPanel(new BorderLayout(10, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setColor(BORDER_SUBTLE);
                g2.drawLine(0, 0, getWidth(), 0);
                g2.dispose();
            }
        };
        singersBar.setOpaque(false);
        singersBar.setBorder(new EmptyBorder(8, 2, 0, 2));

        JPanel singersLabelBox = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 4));
        singersLabelBox.setOpaque(false);
        JLabel singersTitle = new JLabel("CA SĨ TRONG PHÒNG");
        singersTitle.setFont(new Font("Segoe UI", Font.BOLD, 11));
        singersTitle.setForeground(ACCENT_CYAN);
        singersLabelBox.add(singersTitle);
        singersLabelBox.add(usersCountBadge);
        singersBar.add(singersLabelBox, BorderLayout.WEST);

        singersStripPanel.setOpaque(false);
        JScrollPane singersScroll = new JScrollPane(singersStripPanel,
                ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        singersScroll.setOpaque(false);
        singersScroll.getViewport().setOpaque(false);
        singersScroll.setBorder(BorderFactory.createEmptyBorder());
        singersScroll.getHorizontalScrollBar().setPreferredSize(new Dimension(0, 5));
        singersScroll.getHorizontalScrollBar().setUI(new DarkScrollBarUI());
        singersScroll.setPreferredSize(new Dimension(0, 30));
        singersBar.add(singersScroll, BorderLayout.CENTER);

        topBar.add(singersBar, BorderLayout.SOUTH);
        return topBar;
    }

    private JComponent buildLeftSidebar() {
        JPanel leftPanel = new JPanel(new GridLayout(2, 1, 0, 12));
        leftPanel.setOpaque(false);
        leftPanel.setPreferredSize(new Dimension(325, 0));

        // Thẻ trên: BÀI TIẾP THEO
        RoundedPanel queueCard = new RoundedPanel(18, BG_CARD);
        queueCard.setLayout(new BorderLayout(0, 10));
        queueCard.setBorder(new EmptyBorder(13, 14, 13, 14));

        JPanel queueHeader = new JPanel(new BorderLayout());
        queueHeader.setOpaque(false);
        JLabel queueTitle = new JLabel("BÀI TIẾP THEO");
        queueTitle.setFont(new Font("Segoe UI", Font.BOLD, 12));
        queueTitle.setForeground(ACCENT_CYAN);
        queueHeader.add(queueTitle, BorderLayout.WEST);
        queueHeader.add(queueCountBadge, BorderLayout.EAST);
        queueCard.add(queueHeader, BorderLayout.NORTH);

        queueListPanel.setLayout(new BoxLayout(queueListPanel, BoxLayout.Y_AXIS));
        queueListPanel.setBackground(BG_INNER);
        queueListPanel.setBorder(new EmptyBorder(6, 6, 6, 6));
        queueCard.add(wrapScroll(queueListPanel), BorderLayout.CENTER);
        leftPanel.add(queueCard);

        // Thẻ dưới: THƯ VIỆN BÀI HÁT (2 Tab: Có sẵn | Tìm Online dùng CardLayout)
        RoundedPanel libraryCard = new RoundedPanel(18, BG_CARD);
        libraryCard.setLayout(new BorderLayout(0, 10));
        libraryCard.setBorder(new EmptyBorder(13, 14, 13, 14));

        JPanel libraryHeader = new JPanel(new BorderLayout(6, 0));
        libraryHeader.setOpaque(false);

        JPanel tabButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        tabButtons.setOpaque(false);
        btnTabLocal.setBorder(new EmptyBorder(4, 10, 4, 10));
        btnTabLocal.setFont(new Font("Segoe UI", Font.BOLD, 11));
        btnTabOnline.setBorder(new EmptyBorder(4, 10, 4, 10));
        btnTabOnline.setFont(new Font("Segoe UI", Font.BOLD, 11));
        tabButtons.add(btnTabLocal);
        tabButtons.add(btnTabOnline);
        libraryHeader.add(tabButtons, BorderLayout.WEST);
        libraryHeader.add(libraryCountBadge, BorderLayout.EAST);
        libraryCard.add(libraryHeader, BorderLayout.NORTH);

        libraryListPanel.setLayout(new BoxLayout(libraryListPanel, BoxLayout.Y_AXIS));
        libraryListPanel.setBackground(BG_INNER);
        libraryListPanel.setBorder(new EmptyBorder(6, 6, 6, 6));
        JScrollPane localScrollPane = wrapScroll(libraryListPanel);

        JPanel onlinePanel = new JPanel(new BorderLayout(0, 8));
        onlinePanel.setOpaque(false);

        JPanel searchRow = new JPanel(new BorderLayout(6, 0));
        searchRow.setOpaque(false);
        txtSearchOnline.setToolTipText("Nhập tên bài hát (nhấn Enter để tìm)");
        btnSearchOnline.setForeground(new Color(10, 18, 28));
        btnSearchOnline.setBorder(new EmptyBorder(6, 12, 6, 12));
        searchRow.add(txtSearchOnline, BorderLayout.CENTER);
        searchRow.add(btnSearchOnline, BorderLayout.EAST);
        onlinePanel.add(searchRow, BorderLayout.NORTH);

        onlineList.setBackground(BG_INNER);
        onlineList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        onlineList.setCellRenderer(new OnlineSongCellRenderer());
        onlineList.setFixedCellHeight(42);
        onlinePanel.add(wrapScroll(onlineList), BorderLayout.CENTER);

        lblOnlineStatus.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        lblOnlineStatus.setForeground(ACCENT_CYAN);
        lblOnlineStatus.setBorder(new EmptyBorder(2, 2, 0, 2));
        onlinePanel.add(lblOnlineStatus, BorderLayout.SOUTH);

        libraryCards.setOpaque(false);
        libraryCards.add(localScrollPane, "LOCAL");
        libraryCards.add(onlinePanel, "ONLINE");
        libraryCard.add(libraryCards, BorderLayout.CENTER);
        leftPanel.add(libraryCard);

        return leftPanel;
    }

    private JComponent buildCenterStage() {
        RoundedPanel stageCard = new RoundedPanel(20, BG_CARD);
        stageCard.setLayout(new BorderLayout(0, 10));
        stageCard.setBorder(new EmptyBorder(12, 18, 14, 18));

        // Đỉnh trên cùng: CHỈ giữ thanh pill thông số mạng tiếng Anh gọn gàng (nhường tối đa diện tích cho LYRICS)
        JPanel pillWrap = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        pillWrap.setOpaque(false);
        RoundedPanel netPill = new RoundedPanel(20, BG_INNER, new Color(0, 229, 255, 65));
        netPill.setLayout(new BorderLayout());
        netPill.setBorder(new EmptyBorder(4, 16, 4, 18));
        netStatsLabel.setFont(new Font("Consolas", Font.PLAIN, 12));
        netStatsLabel.setForeground(ACCENT_CYAN);
        netStatsLabel.setBorder(new EmptyBorder(0, 4, 0, 6));
        netPill.add(netStatsLabel, BorderLayout.CENTER);
        pillWrap.add(netPill);
        stageCard.add(pillWrap, BorderLayout.NORTH);

        // Khung giữa: LYRICS (chiếm tối đa diện tích giải phóng từ hàng dưới)
        stageCard.add(lyricsPanel, BorderLayout.CENTER);

        // Hàng chia đôi phía dưới thu gọn (~1/3 chiều cao cũ: 66px): ~40% trái (MIC) / ~60% phải (TRỰC TIẾP)
        RoundedPanel micCard = new RoundedPanel(14, BG_INNER, new Color(255, 255, 255, 22));
        micCard.setLayout(new BorderLayout(0, 4));
        micCard.setBorder(new EmptyBorder(6, 10, 6, 10));
        JLabel micTitle = new JLabel("MIC");
        micTitle.setFont(new Font("Segoe UI", Font.BOLD, 10));
        micTitle.setForeground(ACCENT_CYAN);
        micCard.add(micTitle, BorderLayout.NORTH);
        micCard.add(visualizer, BorderLayout.CENTER);

        RoundedPanel logCard = new RoundedPanel(14, BG_INNER, new Color(255, 255, 255, 22));
        logCard.setLayout(new BorderLayout(0, 3));
        logCard.setBorder(new EmptyBorder(6, 10, 5, 10));
        JLabel logTitle = new JLabel("TRỰC TIẾP");
        logTitle.setFont(new Font("Segoe UI", Font.BOLD, 10));
        logTitle.setForeground(TEXT_MUTED);
        logCard.add(logTitle, BorderLayout.NORTH);

        logArea.setEditable(false);
        logArea.setLineWrap(true);
        logArea.setWrapStyleWord(true);
        logArea.setFont(new Font("Consolas", Font.PLAIN, 11));
        logArea.setBackground(BG_INNER);
        logArea.setForeground(new Color(205, 215, 240));
        logArea.setBorder(new EmptyBorder(0, 2, 0, 2));
        logCard.add(wrapScrollBorderless(logArea), BorderLayout.CENTER);

        JPanel bottomSplit = new JPanel(null) {
            @Override
            public void doLayout() {
                int w = getWidth();
                int h = getHeight();
                int gap = 12;
                int leftW = Math.max(120, (int) Math.round((w - gap) * 0.40));
                int rightW = Math.max(120, w - gap - leftW);
                micCard.setBounds(0, 0, leftW, h);
                logCard.setBounds(leftW + gap, 0, rightW, h);
            }
        };
        bottomSplit.setOpaque(false);
        bottomSplit.setPreferredSize(new Dimension(0, 66));
        bottomSplit.add(micCard);
        bottomSplit.add(logCard);

        stageCard.add(bottomSplit, BorderLayout.SOUTH);
        return stageCard;
    }

    private JComponent buildBottomBar() {
        RoundedPanel bottomBar = new RoundedPanel(18, BG_CARD);
        bottomBar.setLayout(new BorderLayout(12, 0));
        bottomBar.setBorder(new EmptyBorder(10, 16, 10, 16));

        // Cụm trái: Tạm dừng, Tiếp tục, Dừng, Ghi âm
        JPanel playbackControls = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        playbackControls.setOpaque(false);
        playbackControls.add(pauseBtn);
        playbackControls.add(resumeBtn);
        playbackControls.add(stopBtn);
        playbackControls.add(recordBtn);
        bottomBar.add(playbackControls, BorderLayout.WEST);

        // Cụm phải: Mic: BẬT + chọn mic, thanh trượt Nhạc, thanh trượt Giọng
        JPanel audioControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        audioControls.setOpaque(false);
        audioControls.add(micBtn);
        micConfigBtn.setToolTipText("Chọn thiết bị Micro & Độ nhạy (Gain)");
        micConfigBtn.setBorder(new EmptyBorder(7, 9, 7, 9));
        audioControls.add(micConfigBtn);

        JLabel musicLabel = createIconMutedLabel("Nhạc", new VectorIcon(VectorIcon.Type.MUSIC, 14, ACCENT_PINK));
        audioControls.add(musicLabel);
        styleSlider(musicSlider, ACCENT_PINK);
        musicSlider.setPreferredSize(new Dimension(78, 26));
        musicValueLabel.setForeground(ACCENT_PINK);
        musicValueLabel.setFont(new Font("Segoe UI", Font.BOLD, 11));
        musicValueLabel.setPreferredSize(new Dimension(34, 20));
        audioControls.add(musicSlider);
        audioControls.add(musicValueLabel);

        JLabel vocalLabel = createIconMutedLabel("Giọng", new VectorIcon(VectorIcon.Type.VOCAL, 14, ACCENT_CYAN));
        audioControls.add(vocalLabel);
        styleSlider(vocalSlider, ACCENT_CYAN);
        vocalSlider.setPreferredSize(new Dimension(78, 26));
        vocalValueLabel.setForeground(ACCENT_CYAN);
        vocalValueLabel.setFont(new Font("Segoe UI", Font.BOLD, 11));
        vocalValueLabel.setPreferredSize(new Dimension(38, 20));
        audioControls.add(vocalSlider);
        audioControls.add(vocalValueLabel);

        JLabel outputLabel = new JLabel("Loa");
        outputLabel.setForeground(TEXT_SECONDARY);
        outputLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
        audioControls.add(outputLabel);
        styleSlider(outputSlider, ACCENT_GREEN);
        outputSlider.setPreferredSize(new Dimension(78, 26));
        outputValueLabel.setForeground(ACCENT_GREEN);
        outputValueLabel.setFont(new Font("Segoe UI", Font.BOLD, 11));
        outputValueLabel.setPreferredSize(new Dimension(38, 20));
        audioControls.add(outputSlider);
        audioControls.add(outputValueLabel);

        bottomBar.add(audioControls, BorderLayout.EAST);
        return bottomBar;
    }

    private void initListeners() {
        roomsBtn.addActionListener(e -> showRoomConfigDialog(false));
        createRoomBtn.addActionListener(e -> showRoomConfigDialog(true));
        accountBtn.addActionListener(e -> showAccountDialog());
        friendsBtn.addActionListener(e -> showFriendsDialog());
        connectBtn.addActionListener(e -> {
            if (connected.get()) {
                disconnect();
            } else {
                connect(false);
            }
        });

        pauseBtn.addActionListener(e -> sendCommand("PAUSE"));
        resumeBtn.addActionListener(e -> sendCommand("RESUME"));
        stopBtn.addActionListener(e -> sendCommand("STOP"));
        recordBtn.addActionListener(e -> toggleRecord());

        btnTabLocal.addActionListener(e -> switchLibraryTab(false));
        btnTabOnline.addActionListener(e -> switchLibraryTab(true));
        btnSearchOnline.addActionListener(e -> triggerOnlineSearch());
        txtSearchOnline.addActionListener(e -> triggerOnlineSearch());
        onlineList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() >= 1) {
                    int idx = onlineList.locationToIndex(e.getPoint());
                    if (idx >= 0 && e.getClickCount() == 2) {
                        requestOnlineAdd(onlineModel.getElementAt(idx));
                    }
                }
            }
        });
        lyricsPanel.setOffsetListener(deltaMs -> {
            lyricsOffsetMs += deltaMs;
            updateLyricsDisplay();
        });

        micBtn.addActionListener(e -> {
            if (mic == null) {
                appendLog("Không tìm thấy micro.");
                return;
            }
            boolean on = !micOn.get();
            micOn.set(on);
            updateMicButtonVisual(on);
        });
        micConfigBtn.addActionListener(e -> showMicSettingsMenu());

        musicSlider.addChangeListener(e -> {
            int val = musicSlider.getValue();
            musicVolume = val / 100f;
            musicValueLabel.setText(val + "%");
        });

        vocalSlider.addChangeListener(e -> {
            int val = vocalSlider.getValue();
            vocalVolume = val / 100f;
            vocalValueLabel.setText(val + "%");
        });

        outputSlider.addChangeListener(e -> {
            int val = outputSlider.getValue();
            outputVolume = val / 100f;
            outputValueLabel.setText(val + "%");
        });

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                disconnect();
                dispose();
                System.exit(0);
            }
        });

        new Timer(100, e -> {
            if (connected.get()) {
                updateLyricsDisplay();
            }
        }).start();

        new Timer(500, e -> {
            if (connected.get()) {
                netStatsLabel.setText(String.format("Loss: %.1f%%  |  Jitter: %d ms  |  Buffer: %d",
                        jitterBuffer.getPacketLossPercent(),
                        jitterBuffer.getJitterMs(),
                        jitterBuffer.getBufferSize()));
            }
        }).start();

        // Cập nhật lời bài hát / khung hình video định kỳ mỗi 50 ms theo vị trí phát thực tế
        new Timer(50, e -> {
            if (connected.get() && songActive) {
                updateLyricsDisplay();
            }
        }).start();
    }

    private void updateMicButtonVisual(boolean on) {
        if (on) {
            micBtn.setText("Mic: BẬT");
            micBtn.setIcon(new VectorIcon(VectorIcon.Type.MIC, 14, Color.WHITE));
            micBtn.setAccentColor(ACCENT_GREEN);
        } else {
            micBtn.setText("Mic: TẮT");
            micBtn.setIcon(new VectorIcon(VectorIcon.Type.MIC_OFF, 14, TEXT_SECONDARY));
            micBtn.setAccentColor(BG_CARD_ALT);
        }
    }

    /**
     * Hộp thoại gọn gàng chứa 4 ô nhập liệu (Server, Name, Room, Pass) khi bấm "Phòng" hoặc "+ Tạo phòng".
     */
    private void showRoomConfigDialog(boolean createMode) {
        JDialog dialog = new JDialog(this, createMode ? "Tạo phòng mới" : "Thiết lập phòng", true);
        dialog.setResizable(false);

        JPanel wrapper = new JPanel(new BorderLayout(0, 14));
        wrapper.setBackground(BG_DARK);
        wrapper.setBorder(new EmptyBorder(16, 18, 16, 18));

        JPanel head = new JPanel(new BorderLayout(0, 4));
        head.setOpaque(false);
        JLabel title = new JLabel(createMode ? "TẠO PHÒNG KARAOKE MỚI" : "CẤU HÌNH KẾT NỐI & PHÒNG");
        title.setFont(new Font("Segoe UI", Font.BOLD, 15));
        title.setForeground(createMode ? ACCENT_CYAN : ACCENT_PINK);
        JLabel subtitle = new JLabel(createMode
                ? "Nhập thông tin phòng mới (mật khẩu có thể để trống nếu là phòng công khai)"
                : "Thiết lập địa chỉ máy chủ, tên hiển thị và phòng muốn tham gia");
        subtitle.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        subtitle.setForeground(TEXT_MUTED);
        head.add(title, BorderLayout.NORTH);
        head.add(subtitle, BorderLayout.SOUTH);
        wrapper.add(head, BorderLayout.NORTH);

        RoundedPanel formCard = new RoundedPanel(14, BG_CARD);
        formCard.setLayout(new GridBagLayout());
        formCard.setBorder(new EmptyBorder(14, 16, 14, 16));

        addDialogFormRow(formCard, 0, "Server", hostField);
        addDialogFormRow(formCard, 1, "Name", nameField);
        addDialogFormRow(formCard, 2, "Room", roomField);
        addDialogFormRow(formCard, 3, "Pass", passField);
        wrapper.add(formCard, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout(8, 0));
        footer.setOpaque(false);

        NeonButton browseRoomsBtn = new NeonButton("Danh sách phòng", BG_CARD_ALT,
                new VectorIcon(VectorIcon.Type.REFRESH, 13, ACCENT_CYAN));
        browseRoomsBtn.addActionListener(e -> fetchRooms(dialog));
        footer.add(browseRoomsBtn, BorderLayout.WEST);

        JPanel rightBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        rightBtns.setOpaque(false);

        NeonButton closeBtn = new NeonButton(createMode ? "Hủy" : "Lưu & Đóng", BG_CARD_ALT);
        closeBtn.addActionListener(e -> dialog.dispose());
        rightBtns.add(closeBtn);

        if (!connected.get()) {
            NeonButton actionBtn = createMode
                    ? new NeonButton("+ Tạo & Vào phòng", ACCENT_CYAN)
                    : new NeonButton("Kết nối ngay", ACCENT_PINK);
            if (createMode) {
                actionBtn.setForeground(new Color(10, 18, 28));
            }
            actionBtn.addActionListener(e -> {
                dialog.dispose();
                connect(createMode);
            });
            rightBtns.add(actionBtn);
        }

        footer.add(rightBtns, BorderLayout.EAST);
        wrapper.add(footer, BorderLayout.SOUTH);

        dialog.setContentPane(wrapper);
        dialog.pack();
        dialog.setMinimumSize(new Dimension(450, dialog.getHeight()));
        dialog.setLocationRelativeTo(this);
        dialog.setVisible(true);
    }

    private void addDialogFormRow(JPanel form, int row, String labelText, JComponent field) {
        GridBagConstraints lc = new GridBagConstraints();
        lc.gridx = 0;
        lc.gridy = row;
        lc.anchor = GridBagConstraints.WEST;
        lc.insets = new Insets(row == 0 ? 0 : 10, 0, 0, 14);
        JLabel lbl = new JLabel(labelText);
        lbl.setForeground(TEXT_SECONDARY);
        lbl.setFont(new Font("Segoe UI", Font.BOLD, 12));
        lbl.setPreferredSize(new Dimension(64, 24));
        form.add(lbl, lc);

        GridBagConstraints fc = new GridBagConstraints();
        fc.gridx = 1;
        fc.gridy = row;
        fc.weightx = 1.0;
        fc.fill = GridBagConstraints.HORIZONTAL;
        fc.insets = new Insets(row == 0 ? 0 : 10, 0, 0, 0);
        form.add(field, fc);
    }

    private void fetchRooms(Window owner) {
        String host = hostField.getText().trim();
        if (host.isEmpty()) host = "127.0.0.1";
        final String targetHost = host;
        if (connected.get()) {
            sendCommand("ROOMS");
            return;
        }
        new Thread(() -> {
            try (Socket s = new Socket(targetHost, Protocol.TCP_PORT);
                 BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                 PrintWriter o = new PrintWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8), true)) {
                o.println("ROOMS");
                String resp = in.readLine();
                SwingUtilities.invokeLater(() -> {
                    if (resp != null && resp.startsWith("ROOMLIST ")) {
                        showRoomListDialog(owner, resp.substring(9).trim());
                    } else {
                        appendLog("Phản hồi danh sách phòng: " + resp);
                    }
                });
            } catch (IOException ex) {
                SwingUtilities.invokeLater(() -> {
                    appendLog("Không thể tải danh sách phòng: " + ex.getMessage());
                    JOptionPane.showMessageDialog(owner != null ? owner : this,
                            "Không thể kết nối tới máy chủ để lấy danh sách phòng:\n" + ex.getMessage(),
                            "Lỗi kết nối", JOptionPane.ERROR_MESSAGE);
                });
            }
        }, "ui-rooms-fetch").start();
    }

    private void showRoomListDialog(Window owner, String raw) {
        if (raw.isEmpty()) {
            JOptionPane.showMessageDialog(owner != null ? owner : this,
                    "Hiện chưa có phòng nào đang hoạt động.", "Danh sách phòng", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        List<String> labels = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (String item : raw.split(";")) {
            String[] p = item.split("\\|");
            if (p.length >= 3) {
                names.add(p[0]);
                labels.add(p[0] + "  (" + p[1] + " người)" + ("1".equals(p[2]) ? "  [CÓ MẬT KHẨU]" : ""));
            }
        }
        if (labels.isEmpty()) return;

        JDialog picker = new JDialog(owner != null ? owner : this, "Danh sách phòng", Dialog.ModalityType.APPLICATION_MODAL);
        picker.setResizable(false);
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(BG_DARK);
        root.setBorder(new EmptyBorder(14, 16, 14, 16));

        JLabel title = new JLabel("CHỌN PHÒNG ĐANG HOẠT ĐỘNG");
        title.setFont(new Font("Segoe UI", Font.BOLD, 13));
        title.setForeground(ACCENT_CYAN);
        root.add(title, BorderLayout.NORTH);

        JList<String> list = new JList<>(labels.toArray(new String[0]));
        list.setSelectedIndex(0);
        styleList(list);
        JScrollPane sp = wrapScroll(list);
        sp.setPreferredSize(new Dimension(340, 180));
        root.add(sp, BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btns.setOpaque(false);
        NeonButton cancelBtn = new NeonButton("Đóng", BG_CARD_ALT);
        cancelBtn.addActionListener(e -> picker.dispose());
        NeonButton selectBtn = new NeonButton("Chọn phòng", ACCENT_PINK);
        selectBtn.addActionListener(e -> {
            int idx = list.getSelectedIndex();
            if (idx >= 0 && !connected.get()) {
                roomField.setText(names.get(idx));
            }
            picker.dispose();
        });
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    int idx = list.getSelectedIndex();
                    if (idx >= 0 && !connected.get()) {
                        roomField.setText(names.get(idx));
                    }
                    picker.dispose();
                }
            }
        });
        btns.add(cancelBtn);
        if (!connected.get()) {
            btns.add(selectBtn);
        }
        root.add(btns, BorderLayout.SOUTH);

        picker.setContentPane(root);
        picker.pack();
        picker.setLocationRelativeTo(owner != null ? owner : this);
        picker.setVisible(true);
    }

    // --- Hộp thoại TÀI KHOẢN & BẠN BÈ ---

    private String sendQuickTcpRequest(String command) throws IOException {
        String host = hostField.getText().trim();
        if (host.isEmpty()) host = "127.0.0.1";
        try (Socket s = new Socket(host, Protocol.TCP_PORT);
             BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter o = new PrintWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8), true)) {
            o.println(command);
            return in.readLine();
        }
    }

    private void showAccountDialog() {
        JDialog dialog = new JDialog(this, "Tài khoản ca sĩ", true);
        dialog.setResizable(false);

        JPanel wrapper = new JPanel(new BorderLayout(0, 12));
        wrapper.setBackground(BG_DARK);
        wrapper.setBorder(new EmptyBorder(16, 18, 16, 18));

        CardLayout cardLayout = new CardLayout();
        JPanel cards = new JPanel(cardLayout);
        cards.setOpaque(false);

        // --- CARD 1: AUTH (Chưa đăng nhập) ---
        JPanel authCard = new JPanel(new BorderLayout(0, 12));
        authCard.setOpaque(false);

        JPanel authHead = new JPanel(new BorderLayout(0, 4));
        authHead.setOpaque(false);
        JLabel authTitle = new JLabel("ĐĂNG NHẬP / ĐĂNG KÝ TÀI KHOẢN");
        authTitle.setFont(new Font("Segoe UI", Font.BOLD, 15));
        authTitle.setForeground(ACCENT_PINK);
        JLabel authSub = new JLabel("Đăng nhập để lưu lịch sử bài đã hát và điểm số");
        authSub.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        authSub.setForeground(TEXT_MUTED);
        authHead.add(authTitle, BorderLayout.NORTH);
        authHead.add(authSub, BorderLayout.SOUTH);
        authCard.add(authHead, BorderLayout.NORTH);

        RoundedPanel formCard = new RoundedPanel(14, BG_CARD);
        formCard.setLayout(new GridBagLayout());
        formCard.setBorder(new EmptyBorder(14, 16, 14, 16));
        JTextField userField = createStyledField(nameField.getText().trim(), 18);
        JPasswordField passwordField = createStyledPasswordField(18);
        addDialogFormRow(formCard, 0, "Tài khoản", userField);
        addDialogFormRow(formCard, 1, "Mật khẩu", passwordField);
        authCard.add(formCard, BorderLayout.CENTER);

        JPanel authFooter = new JPanel(new BorderLayout(8, 0));
        authFooter.setOpaque(false);
        JLabel authFeedback = new JLabel(" ");
        authFeedback.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        authFeedback.setForeground(ACCENT_CYAN);
        authFooter.add(authFeedback, BorderLayout.NORTH);

        JPanel authBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 6));
        authBtns.setOpaque(false);
        NeonButton regBtn = new NeonButton("Đăng ký", BG_CARD_ALT);
        NeonButton loginBtn = new NeonButton("Đăng nhập", ACCENT_PINK);
        NeonButton authCloseBtn = new NeonButton("Đóng", BG_CARD_ALT);
        authCloseBtn.addActionListener(e -> dialog.dispose());
        authBtns.add(regBtn);
        authBtns.add(loginBtn);
        authBtns.add(authCloseBtn);
        authFooter.add(authBtns, BorderLayout.SOUTH);
        authCard.add(authFooter, BorderLayout.SOUTH);

        // --- CARD 2: PROFILE (Đã đăng nhập: Tên + Danh sách bài đã hát & điểm) ---
        JPanel profileCard = new JPanel(new BorderLayout(0, 12));
        profileCard.setOpaque(false);

        JPanel profHead = new JPanel(new BorderLayout(0, 4));
        profHead.setOpaque(false);
        JLabel profNameLbl = new JLabel("Tài khoản");
        profNameLbl.setFont(new Font("Segoe UI", Font.BOLD, 16));
        profNameLbl.setForeground(ACCENT_GREEN);
        JLabel profSummaryLbl = new JLabel("Đang tải lịch sử hát...");
        profSummaryLbl.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        profSummaryLbl.setForeground(TEXT_SECONDARY);
        profHead.add(profNameLbl, BorderLayout.NORTH);
        profHead.add(profSummaryLbl, BorderLayout.SOUTH);
        profileCard.add(profHead, BorderLayout.NORTH);

        DefaultListModel<HistoryEntry> historyModel = new DefaultListModel<>();
        JList<HistoryEntry> historyList = new JList<>(historyModel);
        historyList.setBackground(BG_INNER);
        historyList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        historyList.setCellRenderer(new HistoryCellRenderer());
        historyList.setFixedCellHeight(42);
        JScrollPane histScroll = wrapScroll(historyList);
        histScroll.setPreferredSize(new Dimension(430, 215));
        profileCard.add(histScroll, BorderLayout.CENTER);

        JPanel profBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        profBtns.setOpaque(false);
        NeonButton refreshHistBtn = new NeonButton("Làm mới", BG_CARD_ALT);
        NeonButton logoutBtn = new NeonButton("Đăng xuất", BG_CARD_ALT);
        NeonButton profCloseBtn = new NeonButton("Đóng", ACCENT_PINK);
        profCloseBtn.addActionListener(e -> dialog.dispose());
        profBtns.add(refreshHistBtn);
        profBtns.add(logoutBtn);
        profBtns.add(profCloseBtn);
        profileCard.add(profBtns, BorderLayout.SOUTH);

        cards.add(authCard, "AUTH");
        cards.add(profileCard, "PROFILE");
        wrapper.add(cards, BorderLayout.CENTER);

        Runnable loadProfileHistory = () -> {
            String acc = loggedInAccount;
            if (acc == null) return;
            profNameLbl.setText("Ca sĩ: " + acc + (connected.get() ? ("  •  Phòng: " + currentRoom) : ""));
            profSummaryLbl.setText("Đang tải danh sách bài đã hát...");
            new Thread(() -> {
                try {
                    String resp = sendQuickTcpRequest(Protocol.CMD_HISTORY + " " + acc);
                    SwingUtilities.invokeLater(() -> {
                        historyModel.clear();
                        int sum = 0;
                        if (resp != null && resp.startsWith("HISTORYLIST ")) {
                            String raw = resp.substring(12).trim();
                            if (!raw.isEmpty()) {
                                for (String item : raw.split(";")) {
                                    String[] p = item.split("\\|", 3);
                                    if (p.length == 3) {
                                        try {
                                            String time = p[0];
                                            int score = Integer.parseInt(p[1]);
                                            String song = new String(Base64.getDecoder().decode(p[2]), StandardCharsets.UTF_8);
                                            historyModel.addElement(new HistoryEntry(song, time, score));
                                            sum += score;
                                        } catch (Exception ignored) {
                                        }
                                    }
                                }
                            }
                        }
                        if (historyModel.isEmpty()) {
                            profSummaryLbl.setText("Chưa có bài hát nào được ghi nhận điểm");
                        } else {
                            double avg = (double) sum / historyModel.size();
                            profSummaryLbl.setText(String.format("Đã hát: %d bài  |  Điểm trung bình: %.1f/100",
                                    historyModel.size(), avg));
                        }
                    });
                } catch (IOException ex) {
                    SwingUtilities.invokeLater(() -> profSummaryLbl.setText("Không tải được lịch sử: " + ex.getMessage()));
                }
            }, "ui-history").start();
        };

        refreshHistBtn.addActionListener(e -> loadProfileHistory.run());
        logoutBtn.addActionListener(e -> {
            loggedInAccount = null;
            accountBtn.setText("Tài khoản");
            authFeedback.setForeground(ACCENT_ORANGE);
            authFeedback.setText("Đã đăng xuất tài khoản.");
            cardLayout.show(cards, "AUTH");
            dialog.pack();
            dialog.setLocationRelativeTo(this);
        });

        java.util.function.Consumer<Boolean> submitAuth = isRegister -> {
            String u = userField.getText().trim().replaceAll("\\s+", "_");
            String p = new String(passwordField.getPassword()).trim();
            if (u.isEmpty() || p.isEmpty()) {
                authFeedback.setForeground(ACCENT_ORANGE);
                authFeedback.setText("Vui lòng nhập đầy đủ tài khoản và mật khẩu.");
                return;
            }
            regBtn.setEnabled(false);
            loginBtn.setEnabled(false);
            authFeedback.setForeground(ACCENT_CYAN);
            authFeedback.setText(isRegister ? "Đang đăng ký..." : "Đang đăng nhập...");
            String cmd = (isRegister ? Protocol.CMD_REGISTER : Protocol.CMD_LOGIN) + " " + u + " " + p;
            new Thread(() -> {
                try {
                    String resp = sendQuickTcpRequest(cmd);
                    SwingUtilities.invokeLater(() -> {
                        regBtn.setEnabled(true);
                        loginBtn.setEnabled(true);
                        if (resp != null && (resp.startsWith("REGISTERED ") || resp.startsWith("LOGGED_IN "))) {
                            String acc = resp.split("\\s+", 2)[1].trim();
                            loggedInAccount = acc;
                            accountBtn.setText(acc);
                            if (!connected.get()) {
                                nameField.setText(acc);
                            }
                            appendLog("[Tài khoản] Đã đăng nhập: " + acc);
                            cardLayout.show(cards, "PROFILE");
                            dialog.pack();
                            dialog.setLocationRelativeTo(this);
                            loadProfileHistory.run();
                        } else {
                            authFeedback.setForeground(ACCENT_RED);
                            authFeedback.setText(resp != null ? resp.replaceFirst("^ERR\\s+", "") : "Không có phản hồi từ Server.");
                        }
                    });
                } catch (IOException ex) {
                    SwingUtilities.invokeLater(() -> {
                        regBtn.setEnabled(true);
                        loginBtn.setEnabled(true);
                        authFeedback.setForeground(ACCENT_RED);
                        authFeedback.setText("Lỗi kết nối Server: " + ex.getMessage());
                    });
                }
            }, "ui-auth").start();
        };

        regBtn.addActionListener(e -> submitAuth.accept(true));
        loginBtn.addActionListener(e -> submitAuth.accept(false));
        passwordField.addActionListener(e -> submitAuth.accept(false));

        if (loggedInAccount != null) {
            cardLayout.show(cards, "PROFILE");
            loadProfileHistory.run();
        } else {
            cardLayout.show(cards, "AUTH");
        }

        dialog.setContentPane(wrapper);
        dialog.pack();
        dialog.setMinimumSize(new Dimension(460, dialog.getHeight()));
        dialog.setLocationRelativeTo(this);
        dialog.setVisible(true);
    }

    private void showFriendsDialog() {
        String rawOwner = loggedInAccount != null ? loggedInAccount : nameField.getText().trim();
        String owner = rawOwner.isEmpty() ? "Singer" : rawOwner.replaceAll("\\s+", "_");

        JDialog dialog = new JDialog(this, "Danh sách bạn bè", true);
        dialog.setResizable(false);

        JPanel wrapper = new JPanel(new BorderLayout(0, 12));
        wrapper.setBackground(BG_DARK);
        wrapper.setBorder(new EmptyBorder(16, 18, 16, 18));

        JPanel head = new JPanel(new BorderLayout(0, 4));
        head.setOpaque(false);
        JLabel title = new JLabel("BẠN BÈ (" + owner + ")");
        title.setFont(new Font("Segoe UI", Font.BOLD, 15));
        title.setForeground(ACCENT_CYAN);
        JLabel subtitle = new JLabel("Kết bạn và xem bạn nào đang hát để vào chung phòng");
        subtitle.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        subtitle.setForeground(TEXT_MUTED);
        head.add(title, BorderLayout.NORTH);
        head.add(subtitle, BorderLayout.SOUTH);
        wrapper.add(head, BorderLayout.NORTH);

        JPanel center = new JPanel(new BorderLayout(0, 10));
        center.setOpaque(false);

        JPanel addRow = new JPanel(new BorderLayout(8, 0));
        addRow.setOpaque(false);
        JTextField friendInput = createStyledField("", 16);
        friendInput.setToolTipText("Nhập tên tài khoản hoặc tên ca sĩ muốn kết bạn");
        NeonButton addFriendBtn = new NeonButton("+ Kết bạn", ACCENT_CYAN);
        addFriendBtn.setForeground(new Color(10, 18, 28));
        addRow.add(friendInput, BorderLayout.CENTER);
        addRow.add(addFriendBtn, BorderLayout.EAST);
        center.add(addRow, BorderLayout.NORTH);

        DefaultListModel<FriendEntry> friendsModel = new DefaultListModel<>();
        JList<FriendEntry> friendsList = new JList<>(friendsModel);
        friendsList.setBackground(BG_INNER);
        friendsList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        friendsList.setCellRenderer(new FriendCellRenderer());
        friendsList.setFixedCellHeight(40);
        JScrollPane sp = wrapScroll(friendsList);
        sp.setPreferredSize(new Dimension(420, 210));
        center.add(sp, BorderLayout.CENTER);

        JLabel statusLbl = new JLabel("Đang tải danh sách bạn bè...");
        statusLbl.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        statusLbl.setForeground(ACCENT_CYAN);
        center.add(statusLbl, BorderLayout.SOUTH);
        wrapper.add(center, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        footer.setOpaque(false);

        NeonButton refreshBtn = new NeonButton("Làm mới", BG_CARD_ALT);
        NeonButton removeBtn = new NeonButton("Xóa bạn", BG_CARD_ALT);
        NeonButton joinFriendBtn = new NeonButton("Vào phòng", ACCENT_PINK);
        NeonButton closeBtn = new NeonButton("Đóng", BG_CARD_ALT);

        joinFriendBtn.setEnabled(false);
        removeBtn.setEnabled(false);

        Runnable updateButtons = () -> {
            FriendEntry sel = friendsList.getSelectedValue();
            removeBtn.setEnabled(sel != null);
            joinFriendBtn.setEnabled(sel != null && sel.online && !sel.room.isEmpty());
        };
        friendsList.addListSelectionListener(e -> updateButtons.run());

        java.util.function.Consumer<String> runFriendCmd = cmd -> {
            statusLbl.setForeground(ACCENT_CYAN);
            statusLbl.setText("Đang đồng bộ với Server...");
            new Thread(() -> {
                try {
                    String resp = sendQuickTcpRequest(cmd);
                    SwingUtilities.invokeLater(() -> {
                        if (resp != null && resp.startsWith("FRIENDLIST ")) {
                            friendsModel.clear();
                            String raw = resp.substring(11).trim();
                            if (!raw.isEmpty()) {
                                for (String item : raw.split(";")) {
                                    String[] p = item.split("\\|", 3);
                                    if (p.length >= 2) {
                                        boolean on = "1".equals(p[1]);
                                        String r = p.length >= 3 ? p[2] : "";
                                        friendsModel.addElement(new FriendEntry(p[0], on, r));
                                    }
                                }
                            }
                            updateButtons.run();
                            statusLbl.setForeground(ACCENT_GREEN);
                            statusLbl.setText("Có " + friendsModel.size() + " người bạn.");
                        } else {
                            statusLbl.setForeground(ACCENT_RED);
                            statusLbl.setText(resp != null ? resp.replaceFirst("^ERR\\s+", "") : "Lỗi phản hồi.");
                        }
                    });
                } catch (IOException ex) {
                    SwingUtilities.invokeLater(() -> {
                        statusLbl.setForeground(ACCENT_RED);
                        statusLbl.setText("Không kết nối được Server: " + ex.getMessage());
                    });
                }
            }, "ui-friends").start();
        };

        Runnable doAddFriend = () -> {
            String target = friendInput.getText().trim().replaceAll("\\s+", "_");
            if (target.isEmpty()) return;
            friendInput.setText("");
            runFriendCmd.accept(Protocol.CMD_FRIEND_ADD + " " + owner + " " + target);
        };
        addFriendBtn.addActionListener(e -> doAddFriend.run());
        friendInput.addActionListener(e -> doAddFriend.run());
        refreshBtn.addActionListener(e -> runFriendCmd.accept(Protocol.CMD_FRIENDS + " " + owner));
        removeBtn.addActionListener(e -> {
            FriendEntry sel = friendsList.getSelectedValue();
            if (sel != null) {
                runFriendCmd.accept(Protocol.CMD_FRIEND_REMOVE + " " + owner + " " + sel.name);
            }
        });
        joinFriendBtn.addActionListener(e -> {
            FriendEntry sel = friendsList.getSelectedValue();
            if (sel == null || !sel.online || sel.room.isEmpty()) return;
            dialog.dispose();
            if (connected.get()) {
                if (sel.room.equals(currentRoom)) {
                    appendLog("[Bạn bè] Bạn đã ở cùng phòng với " + sel.name + ".");
                    return;
                }
                disconnect();
            }
            roomField.setText(sel.room);
            passField.setText("");
            connect(false);
        });
        closeBtn.addActionListener(e -> dialog.dispose());

        footer.add(refreshBtn);
        footer.add(removeBtn);
        footer.add(joinFriendBtn);
        footer.add(closeBtn);
        wrapper.add(footer, BorderLayout.SOUTH);

        dialog.setContentPane(wrapper);
        dialog.pack();
        dialog.setLocationRelativeTo(this);
        runFriendCmd.accept(Protocol.CMD_FRIENDS + " " + owner);
        dialog.setVisible(true);
    }

    // --- Tìm kiếm & tải bài hát Online ---

    private void switchLibraryTab(boolean online) {
        if (online) {
            libraryCardLayout.show(libraryCards, "ONLINE");
            btnTabLocal.setAccentColor(BG_CARD_ALT);
            btnTabOnline.setAccentColor(ACCENT_CYAN);
            btnTabOnline.setForeground(new Color(10, 18, 28));
            btnTabLocal.setForeground(TEXT_SECONDARY);
            txtSearchOnline.requestFocusInWindow();
        } else {
            libraryCardLayout.show(libraryCards, "LOCAL");
            btnTabLocal.setAccentColor(ACCENT_PINK);
            btnTabOnline.setAccentColor(BG_CARD_ALT);
            btnTabLocal.setForeground(Color.WHITE);
            btnTabOnline.setForeground(TEXT_SECONDARY);
        }
    }

    private void triggerOnlineSearch() {
        String kw = txtSearchOnline.getText().trim();
        if (kw.isEmpty()) return;
        if (!connected.get()) {
            lblOnlineStatus.setForeground(ACCENT_ORANGE);
            lblOnlineStatus.setText("Hãy kết nối vào phòng trước khi tìm.");
            return;
        }
        lblOnlineStatus.setForeground(ACCENT_CYAN);
        lblOnlineStatus.setText("Đang tìm kiếm trên máy chủ...");
        btnSearchOnline.setEnabled(false);
        String b64 = Base64.getEncoder().encodeToString(kw.getBytes(StandardCharsets.UTF_8));
        sendCommand(Protocol.CMD_ONLINE_SEARCH + " " + b64);
    }

    private void requestOnlineAdd(OnlineSongItem item) {
        if (item == null || !connected.get()) return;
        String tB64 = Base64.getEncoder().encodeToString(item.title.getBytes(StandardCharsets.UTF_8));
        String uB64 = Base64.getEncoder().encodeToString(item.thumbUrl.getBytes(StandardCharsets.UTF_8));
        lblOnlineStatus.setForeground(ACCENT_CYAN);
        lblOnlineStatus.setText("Đang gửi yêu cầu tải: " + item.title);
        appendLog("[Online] Yêu cầu tải: " + item.title);
        sendCommand(Protocol.CMD_ONLINE_ADD + " " + item.videoId + "|" + tB64 + "|" + uB64);
    }

    // --- Tương tác THƯ VIỆN BÀI HÁT & BÀI TIẾP THEO (đồng bộ qua Server) ---

    private void addToQueue(int songId, String title) {
        if (!connected.get()) return;
        sendCommand("QUEUE_ADD " + songId);
        appendLog("[+] Đã thêm vào hàng chờ: " + title);
    }

    private void playQueuedSong(int index) {
        if (!connected.get() || index < 0 || index >= upNextQueue.size()) return;
        sendCommand("QUEUE_PLAY " + index);
    }

    private void removeQueuedSong(int index) {
        if (!connected.get() || index < 0 || index >= upNextQueue.size()) return;
        QueueEntry removed = upNextQueue.get(index);
        if (removed.playing) return;
        sendCommand("QUEUE_REMOVE " + index);
        appendLog("[-] Đã xóa khỏi hàng chờ: " + removed.title);
    }

    private void rebuildSingersStrip() {
        singersStripPanel.removeAll();
        int count = usersModel.size();
        usersCountBadge.setText(String.valueOf(count));

        if (count == 0) {
            JLabel empty = new JLabel("Chưa có ca sĩ nào trong phòng");
            empty.setFont(new Font("Segoe UI", Font.PLAIN, 12));
            empty.setForeground(TEXT_MUTED);
            singersStripPanel.add(empty);
        } else {
            for (int i = 0; i < count; i++) {
                String singerName = usersModel.getElementAt(i);
                singersStripPanel.add(createSingerPill(singerName, i));
            }
        }
        singersStripPanel.revalidate();
        singersStripPanel.repaint();
    }

    private JComponent createSingerPill(String name, int index) {
        Color dotColor = (index % 2 == 0) ? ACCENT_CYAN : ACCENT_PINK;
        RoundedPanel pill = new RoundedPanel(14, BG_CARD_ALT, new Color(dotColor.getRed(), dotColor.getGreen(), dotColor.getBlue(), 75));
        pill.setLayout(new FlowLayout(FlowLayout.LEFT, 6, 3));
        pill.setBorder(new EmptyBorder(0, 5, 0, 10));
        pill.add(new StatusDot(dotColor, 7));
        JLabel lbl = new JLabel(name);
        lbl.setFont(new Font("Segoe UI", Font.BOLD, 11));
        lbl.setForeground(TEXT_PRIMARY);
        lbl.setBorder(new EmptyBorder(0, 0, 0, 4));
        pill.add(lbl);
        return pill;
    }

    private void rebuildQueueUI() {
        queueListPanel.removeAll();
        queueCountBadge.setText(String.valueOf(upNextQueue.size()));

        if (upNextQueue.isEmpty()) {
            queueListPanel.add(createEmptyState("Hàng chờ đang trống", "Chọn bài ở Thư viện để thêm"));
        } else {
            for (int i = 0; i < upNextQueue.size(); i++) {
                QueueEntry entry = upNextQueue.get(i);
                queueListPanel.add(new QueueRowPanel(i, entry, entry.playing));
                if (i < upNextQueue.size() - 1) {
                    queueListPanel.add(Box.createVerticalStrut(4));
                }
            }
            queueListPanel.add(Box.createVerticalGlue());
        }
        queueListPanel.revalidate();
        queueListPanel.repaint();
    }

    private void rebuildLibraryUI() {
        libraryListPanel.removeAll();
        libraryCountBadge.setText(String.valueOf(librarySongs.size()));

        if (librarySongs.isEmpty()) {
            String sub = connected.get()
                    ? "Chưa có file .wav trong songs/"
                    : "Bấm KẾT NỐI để tải bài hát";
            libraryListPanel.add(createEmptyState("Thư viện trống", sub));
        } else {
            for (int i = 0; i < librarySongs.size(); i++) {
                SongEntry entry = librarySongs.get(i);
                libraryListPanel.add(new LibraryRowPanel(entry));
                if (i < librarySongs.size() - 1) {
                    libraryListPanel.add(Box.createVerticalStrut(4));
                }
            }
            libraryListPanel.add(Box.createVerticalGlue());
        }
        libraryListPanel.revalidate();
        libraryListPanel.repaint();
    }

    private JPanel createEmptyState(String title, String subtitle) {
        JPanel outer = new JPanel(new GridBagLayout());
        outer.setOpaque(false);
        outer.setBorder(new EmptyBorder(24, 8, 16, 8));

        JPanel inner = new JPanel();
        inner.setLayout(new BoxLayout(inner, BoxLayout.Y_AXIS));
        inner.setOpaque(false);

        JLabel t = new JLabel(title, SwingConstants.CENTER);
        t.setFont(new Font("Segoe UI", Font.BOLD, 13));
        t.setForeground(TEXT_SECONDARY);
        t.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel s = new JLabel(subtitle, SwingConstants.CENTER) {
            @Override
            public Dimension getPreferredSize() {
                Dimension d = super.getPreferredSize();
                return new Dimension(d.width + 24, d.height);
            }

            @Override
            public Dimension getMaximumSize() {
                return getPreferredSize();
            }
        };
        s.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        s.setForeground(TEXT_MUTED);
        s.setAlignmentX(Component.CENTER_ALIGNMENT);

        inner.add(t);
        inner.add(Box.createVerticalStrut(6));
        inner.add(s);
        outer.add(inner);
        return outer;
    }

    // --- Logic kết nối TCP/UDP & phát/thu âm thanh (GIỮ NGUYÊN) ---

    private void connect(boolean createFirst) {
        String host = hostField.getText().trim();
        String name = nameField.getText().trim();
        String room = roomField.getText().trim();
        String pass = new String(passField.getPassword()).trim();
        if (host.isEmpty()) host = "127.0.0.1";
        if (name.isEmpty()) name = "Singer";
        if (room.isEmpty()) room = "default";
        name = name.replaceAll("\\s+", "_");
        room = room.replaceAll("\\s+", "_");

        connectBtn.setEnabled(false);
        createRoomBtn.setEnabled(false);
        statusDot.setDotColor(ACCENT_ORANGE);
        statusLabel.setText(createFirst ? "Đang tạo phòng..." : "Đang kết nối...");
        statusLabel.setForeground(ACCENT_ORANGE);

        final String finalHost = host;
        final String finalName = name;
        final String finalRoom = room;
        final String finalPass = pass;

        new Thread(() -> {
            try {
                tcp = new Socket(finalHost, Protocol.TCP_PORT);
                try (BufferedReader in = new BufferedReader(
                        new InputStreamReader(tcp.getInputStream(), StandardCharsets.UTF_8))) {
                    out = new PrintWriter(
                            new OutputStreamWriter(tcp.getOutputStream(), StandardCharsets.UTF_8), true);

                    if (createFirst) {
                        out.println(finalPass.isEmpty() ? ("CREATE " + finalRoom) : ("CREATE " + finalRoom + " " + finalPass));
                        String createResp = in.readLine();
                        if (createResp == null || !createResp.startsWith("CREATED ")) {
                            throw new IOException("Cannot create room: " + createResp);
                        }
                    }

                    out.println(finalPass.isEmpty()
                            ? ("JOIN " + finalRoom + " " + finalName)
                            : ("JOIN " + finalRoom + " " + finalName + " " + finalPass));
                    String resp = in.readLine();
                    if (resp == null || !resp.startsWith("JOINED ")) {
                        throw new IOException("Server rejected join: " + resp);
                    }
                    String[] jp = resp.substring(7).trim().split("\\s+");
                    clientId = Short.parseShort(jp[0]);
                    sessionToken = jp.length > 1 ? Integer.parseInt(jp[1]) : 0;
                    currentRoom = jp.length > 2 ? jp[2] : finalRoom;
                    currentHost = finalHost;
                    localPlaying.set(false);
                    localMusicPcm = null;
                    localSongIdx = -1;

                    udp = new DatagramSocket();
                    serverAddr = InetAddress.getByName(finalHost);
                    byte[] reg = new AudioPacket(clientId, sessionToken, 0, 0, new byte[0]).toBytes();
                    udp.send(new DatagramPacket(reg, reg.length, serverAddr, AudioConfig.UDP_PORT));

                    speaker = AudioSystem.getSourceDataLine(AudioConfig.format());
                    speaker.open(AudioConfig.format(), AudioConfig.FRAME_BYTES * 8);
                    speaker.start();

                    mic = openMic(selectedMicMixer);
                    connected.set(true);

                    SwingUtilities.invokeLater(() -> {
                        statusDot.setDotColor(ACCENT_GREEN);
                        statusLabel.setText(currentRoom + " • ID " + clientId);
                        statusLabel.setForeground(ACCENT_GREEN);
                        connectBtn.setText("NGẮT KẾT NỐI");
                        connectBtn.setAccentColor(ACCENT_RED);
                        connectBtn.setEnabled(true);
                        hostField.setEnabled(false);
                        nameField.setEnabled(false);
                        roomField.setEnabled(false);
                        passField.setEnabled(false);
                        createRoomBtn.setEnabled(false);
                        setControlsEnabled(true);
                        if (mic == null) {
                            micBtn.setText("Không có Mic");
                            micBtn.setIcon(new VectorIcon(VectorIcon.Type.MIC_OFF, 14, TEXT_MUTED));
                            micBtn.setAccentColor(BG_CARD_ALT);
                            micBtn.setEnabled(false);
                        } else {
                            micOn.set(true);
                            updateMicButtonVisual(true);
                        }
                        appendLog("[OK] Đã vào phòng '" + currentRoom + "' với tên " + finalName + " (ID=" + clientId + ")");
                        rebuildLibraryUI();
                    });

                    startAudioThreads();
                    sendCommand("SONGS");
                    readTcpLoop(in);
                }
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    JOptionPane.showMessageDialog(this,
                            "Kết nối thất bại: " + ex.getMessage(),
                            "Lỗi kết nối", JOptionPane.ERROR_MESSAGE);
                    connectBtn.setEnabled(true);
                    createRoomBtn.setEnabled(true);
                    statusDot.setDotColor(ACCENT_RED);
                    statusLabel.setText("Ngoại tuyến");
                    statusLabel.setForeground(TEXT_MUTED);
                });
                closeResources();
            }
        }, "connect-thread").start();
    }

    private void startAudioThreads() {
        Thread udpRx = new Thread(() -> {
            byte[] buf = new byte[2048];
            try {
                while (connected.get() && !udp.isClosed()) {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    udp.receive(p);
                    AudioPacket ap = AudioPacket.parse(p.getData(), p.getLength());
                    if (ap != null && ap.payload.length > 0) {
                        jitterBuffer.push(ap);
                    }
                }
            } catch (IOException ignored) {
            }
        }, "ui-udp-rx");
        udpRx.setDaemon(true);
        udpRx.start();

        Thread playback = new Thread(() -> {
            long next = System.nanoTime();
            try {
                while (connected.get() && speaker != null) {
                    byte[] musicFrame = null;
                    byte[] pcm = localMusicPcm;
                    if (localPlaying.get() && pcm != null) {
                        int pos = localPosBytes;
                        if (pos < pcm.length) {
                            int end = Math.min(pos + AudioConfig.FRAME_BYTES, pcm.length);
                            musicFrame = Arrays.copyOfRange(pcm, pos, pos + AudioConfig.FRAME_BYTES);
                            localPosBytes = end;
                        } else {
                            localPlaying.set(false);
                            finalizeSongScoreIfAny(true);
                        }
                    }
                    byte[] voiceFrame = jitterBuffer.poll();
                    if (musicFrame != null || voiceFrame != null) {
                        byte[] mixed = AudioConfig.mixAndScale(
                                musicFrame, Math.round(musicVolume * 100),
                                voiceFrame, Math.round(vocalVolume * 100));
                        byte[] speakerOut = AudioConfig.scaleOutputPcm(mixed, outputVolume);
                        speaker.write(speakerOut, 0, speakerOut.length);
                        WavRecorder rec = recorder;
                        byte[] selfMicFrame = localMicRecordQueue.poll();
                        if (rec != null) {
                            try {
                                byte[] forRec = selfMicFrame != null
                                        ? AudioConfig.mixAndScale(mixed, 100, selfMicFrame, Math.round(vocalVolume * 100))
                                        : mixed;
                                rec.writeFrame(forRec);
                            } catch (IOException ignored) { }
                        }
                    }
                    next += AudioConfig.FRAME_MS * 1_000_000L;
                    long wait = next - System.nanoTime();
                    if (wait > 0) {
                        Thread.sleep(wait / 1_000_000L, (int) (wait % 1_000_000L));
                    } else if (wait < -AudioConfig.FRAME_MS * 5_000_000L) {
                        next = System.nanoTime();
                    }
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }, "ui-audio-play");
        playback.setDaemon(true);
        playback.start();

        Thread micTx = new Thread(() -> {
            byte[] frame = new byte[AudioConfig.FRAME_BYTES];
            int seq = 1;
            long t0 = System.currentTimeMillis();
            while (connected.get() && !udp.isClosed()) {
                TargetDataLine activeMic = mic;
                if (activeMic == null || !activeMic.isOpen()) {
                    try {
                        Thread.sleep(100);
                    } catch (InterruptedException ex) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    continue;
                }
                int n = 0;
                while (n < frame.length && activeMic == mic && connected.get()) {
                    int r = activeMic.read(frame, n, frame.length - n);
                    if (r <= 0) break;
                    n += r;
                }
                if (n < frame.length) continue;
                boolean isOn = micOn.get();
                byte[] processed = isOn ? AudioConfig.amplifyPcm(frame, micGain) : frame;
                if (isOn) {
                    visualizer.pushAudio(processed);
                    if (recorder != null && !localMicRecordQueue.offer(processed)) {
                        localMicRecordQueue.poll();
                        localMicRecordQueue.offer(processed);
                    }
                }
                if (songActive && localPlaying.get()) {
                    recordVoiceFrameForScore(processed, isOn);
                }
                if (isOn) {
                    try {
                        byte[] data = new AudioPacket(clientId, sessionToken, seq++,
                                (int) (System.currentTimeMillis() - t0), processed).toBytes();
                        udp.send(new DatagramPacket(data, data.length, serverAddr, AudioConfig.UDP_PORT));
                    } catch (IOException ignored) {
                    }
                }
            }
        }, "ui-mic-tx");
        micTx.setDaemon(true);
        micTx.start();
    }

    private void readTcpLoop(BufferedReader in) {
        try {
            String line;
            while ((line = in.readLine()) != null) {
                final String msg = line;
                SwingUtilities.invokeLater(() -> handleServerMessage(msg));
            }
        } catch (IOException ignored) {
        } finally {
            if (connected.get()) {
                SwingUtilities.invokeLater(() -> {
                    appendLog("[!] Đã mất kết nối tới máy chủ.");
                    disconnect();
                });
            }
        }
    }

    private void handleServerMessage(String line) {
        if (line.startsWith("ROOMLIST ")) {
            showRoomListDialog(this, line.substring(9).trim());
        } else if (line.startsWith("SONGLIST ")) {
            songsModel.clear();
            songIds.clear();
            librarySongs.clear();
            String raw = line.substring(9).trim();
            if (!raw.isEmpty()) {
                for (String item : raw.split(";")) {
                    String[] parts = item.split("\\|", 2);
                    if (parts.length == 2) {
                        try {
                            int id = Integer.parseInt(parts[0]);
                            String title = parts[1];
                            songIds.add(id);
                            songsModel.addElement(title);
                            librarySongs.add(new SongEntry(id, title));
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
            }
            rebuildLibraryUI();
        } else if (line.startsWith("USERS ")) {
            usersModel.clear();
            String raw = line.substring(6).trim();
            if (!raw.isEmpty()) {
                for (String u : raw.split(",")) {
                    String trimmed = u.trim();
                    if (!trimmed.isEmpty()) {
                        usersModel.addElement(trimmed);
                    }
                }
            }
            rebuildSingersStrip();
        } else if (line.startsWith("QUEUE ")) {
            upNextQueue.clear();
            String raw = line.substring(6).trim();
            if (!raw.isEmpty()) {
                for (String item : raw.split(";")) {
                    String[] parts = item.split("\\|", 3);
                    if (parts.length >= 2) {
                        try {
                            int id = Integer.parseInt(parts[0]);
                            String title = parts[1];
                            boolean playing = parts.length >= 3 && "1".equals(parts[2]);
                            upNextQueue.add(new QueueEntry(id, title, playing));
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
            }
            rebuildQueueUI();
        } else if (line.startsWith("LOAD ")) {
            finalizeSongScoreIfAny(true);
            String[] p = line.substring(5).split("\\s+", 3);
            int songIdx = Integer.parseInt(p[0]);
            int size = Integer.parseInt(p[1]);
            String title = p.length > 2 ? p[2] : "";
            final int reqId = loadRequestSeq.incrementAndGet();
            localPlaying.set(false);
            localMusicPcm = null;
            localSongIdx = -1;
            localPosBytes = 0;
            activeLyricsSongIdx = songIdx;
            activeSongTitle = title;
            resetScoreTracking(title);
            songActive = true;
            currentLyrics.clear();
            firstLyricMs = -1L;
            lyricsOffsetMs = 0L;
            lyricsPanel.clearVideo();
            loadLocalBackgroundAsync(title);
            if (loadLocalLyricsFallback(title)) {
                updateLyricsDisplay();
            } else {
                lyricsPanel.setLoadingLyrics();
            }
            nowPlayingTitle.setText("Đang tải: " + title);
            appendLog("[Tải] Đang tải trước nhạc nền: " + title);
            new Thread(() -> {
                try {
                    byte[] pcm = AudioConfig.downloadSongPcm(currentHost, currentRoom, songIdx, size);
                    if (loadRequestSeq.get() == reqId && connected.get()) {
                        localMusicPcm = pcm;
                        localSongIdx = songIdx;
                        sendCommand("READY " + songIdx);
                    }
                } catch (IOException ex) {
                    SwingUtilities.invokeLater(() -> appendLog("[Lỗi] Không thể tải nhạc nền: " + ex.getMessage()));
                }
            }, "ui-song-preload").start();
        } else if (line.startsWith(Protocol.RES_VIDEO + " ")) {
            String[] p = line.substring(Protocol.RES_VIDEO.length() + 1).trim().split("\\s+");
            if (p.length >= 2) {
                try {
                    int songIdx = Integer.parseInt(p[0]);
                    int size = Integer.parseInt(p[1]);
                    if (songIdx == activeLyricsSongIdx) {
                        if (size <= 0) {
                            lyricsPanel.clearVideo();
                        } else {
                            final int reqId = loadRequestSeq.get();
                            new Thread(() -> {
                                try {
                                    byte[] vidBytes = AudioConfig.downloadSongVideo(currentHost, currentRoom, songIdx, size);
                                    if (loadRequestSeq.get() != reqId || !connected.get()) return;
                                    List<int[]> offsets = parseMjpegFrames(vidBytes);
                                    if (!offsets.isEmpty()) {
                                        SwingUtilities.invokeLater(() -> {
                                            if (loadRequestSeq.get() == reqId && connected.get() && songActive) {
                                                lyricsPanel.setVideoFrames(vidBytes, offsets, 8);
                                            }
                                        });
                                    }
                                } catch (IOException ignored) {
                                }
                            }, "ui-video-preload").start();
                        }
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        } else if (line.startsWith("LYRICS ")) {
            String rest = line.substring(7).trim();
            String[] p = rest.split("\\s+", 2);
            if (p.length >= 2) {
                try {
                    int songIdx = Integer.parseInt(p[0]);
                    String data = p[1].trim();
                    if (songIdx == activeLyricsSongIdx) {
                        if ("NONE".equals(data)) {
                            if (currentLyrics.isEmpty() && !loadLocalLyricsFallback(activeSongTitle)) {
                                lyricsPanel.setNoLyrics();
                            } else {
                                updateLyricsDisplay();
                            }
                        } else {
                            byte[] decoded = Base64.getDecoder().decode(data);
                            String lrcContent = new String(decoded, StandardCharsets.UTF_8);
                            List<LyricLine> parsed = parseLrc(lrcContent);
                            currentLyrics.clear();
                            currentLyrics.addAll(parsed);
                            firstLyricMs = findFirstRealLyricMs();
                            if (currentLyrics.isEmpty()) {
                                if (!loadLocalLyricsFallback(activeSongTitle)) {
                                    lyricsPanel.setNoLyrics();
                                } else {
                                    updateLyricsDisplay();
                                }
                            } else {
                                updateLyricsDisplay();
                            }
                        }
                    }
                } catch (Exception ex) {
                    appendLog("[Lỗi] Không thể đọc lời bài hát: " + ex.getMessage());
                }
            }
        } else if (line.startsWith("BG ")) {
            String rest = line.substring(3).trim();
            String[] p = rest.split("\\s+", 2);
            if (p.length >= 2) {
                try {
                    int songIdx = Integer.parseInt(p[0]);
                    String data = p[1].trim();
                    if (songIdx == activeLyricsSongIdx) {
                        final int bgReqId = bgLoadSeq.get();
                        if ("NONE".equals(data)) {
                            if (!bgLoadedLocally && findLocalBackgroundFile(activeSongTitle) == null) {
                                lyricsPanel.setBackgroundImage(null);
                            }
                        } else if (!bgLoadedLocally) {
                            decodeRemoteBackgroundAsync(data, bgReqId);
                        }
                    }
                } catch (Exception ignored) {
                }
            }
        } else if (line.startsWith("START ")) {
            String[] p = line.substring(6).split("\\s+");
            int songIdx = Integer.parseInt(p[0]);
            int offsetMs = p.length > 1 ? Integer.parseInt(p[1]) : 0;
            int loadedIdx = localSongIdx;
            byte[] pcm = localMusicPcm;
            if (loadedIdx == songIdx && pcm != null) {
                long rawBytes = (long) Math.max(0, offsetMs) * AudioConfig.BYTES_PER_MS;
                int alignedBytes = (int) Math.min(pcm.length, (rawBytes / AudioConfig.FRAME_BYTES) * AudioConfig.FRAME_BYTES);
                alignedBytes -= (alignedBytes % 2);
                if (alignedBytes < pcm.length) {
                    localPosBytes = Math.max(0, alignedBytes);
                    localPlaying.set(true);
                    updatePlaybackButtons(true, true);
                } else {
                    localPosBytes = pcm.length;
                    localPlaying.set(false);
                }
                updateLyricsDisplay();
            }
        } else if (line.startsWith("NOW ")) {
            String song = line.substring(4);
            if ("(none)".equals(song)) {
                finalizeSongScoreIfAny(true);
                localPlaying.set(false);
                songActive = false;
                activeLyricsSongIdx = -1;
                activeSongTitle = "";
                bgLoadSeq.incrementAndGet();
                bgLoadedLocally = false;
                currentLyrics.clear();
                firstLyricMs = -1L;
                lyricsOffsetMs = 0L;
                lyricsPanel.clearVideo();
                lyricsPanel.setBackgroundImage(null);
                lyricsPanel.resetToIdle();
                updatePlaybackButtons(false, false);
                nowPlayingTitle.setText(DEFAULT_SONG_TITLE);
                appendLog("[Dừng] Không có bài hát đang phát.");
            } else {
                nowPlayingTitle.setText(song);
                updatePlaybackButtons(true, true);
                appendLog("[Phát] Đang phát: " + song);
                if (!bgLoadedLocally && !lyricsPanel.hasBackgroundImage()) {
                    loadLocalBackgroundAsync(song);
                }
                if (songActive && !currentLyrics.isEmpty()) {
                    updateLyricsDisplay();
                }
            }
        } else if (line.startsWith("PAUSED ")) {
            localPlaying.set(false);
            String song = line.substring(7);
            nowPlayingTitle.setText(song + " (Tạm dừng)");
            updatePlaybackButtons(true, false);
            appendLog("[Tạm dừng] " + song);
            if (songActive && !currentLyrics.isEmpty()) {
                updateLyricsDisplay();
            }
        } else if (line.startsWith("RESUMED ")) {
            String song = line.substring(8);
            nowPlayingTitle.setText(song);
            updatePlaybackButtons(true, true);
            appendLog("[Tiếp tục] " + song);
            if (songActive && !currentLyrics.isEmpty()) {
                updateLyricsDisplay();
            }
        } else if (line.equals(Protocol.RES_ONLINE_START)) {
            onlineModel.clear();
        } else if (line.startsWith(Protocol.RES_ONLINE_ITEM + " ")) {
            String raw = line.substring(Protocol.RES_ONLINE_ITEM.length() + 1).trim();
            String[] parts = raw.split("\\|", 4);
            if (parts.length == 4) {
                try {
                    String videoId = parts[0];
                    String duration = parts[1];
                    String title = new String(Base64.getDecoder().decode(parts[2]), StandardCharsets.UTF_8);
                    String thumbUrl = new String(Base64.getDecoder().decode(parts[3]), StandardCharsets.UTF_8);
                    onlineModel.addElement(new OnlineSongItem(videoId, duration, title, thumbUrl));
                } catch (Exception ignored) {
                }
            }
        } else if (line.equals(Protocol.RES_ONLINE_END)) {
            btnSearchOnline.setEnabled(connected.get());
            lblOnlineStatus.setForeground(ACCENT_CYAN);
            lblOnlineStatus.setText("Tìm thấy " + onlineModel.size() + " bài — nhấp đúp để tải & hát");
        } else if (line.startsWith(Protocol.RES_ONLINE_STATUS + " ")) {
            try {
                String msg = new String(Base64.getDecoder().decode(line.substring(Protocol.RES_ONLINE_STATUS.length() + 1).trim()), StandardCharsets.UTF_8);
                lblOnlineStatus.setForeground(ACCENT_CYAN);
                lblOnlineStatus.setText(msg);
                appendLog("[Online] " + msg);
            } catch (Exception ignored) {
            }
        } else if (line.startsWith(Protocol.RES_ONLINE_ERR + " ")) {
            btnSearchOnline.setEnabled(connected.get());
            try {
                String err = new String(Base64.getDecoder().decode(line.substring(Protocol.RES_ONLINE_ERR.length() + 1).trim()), StandardCharsets.UTF_8);
                lblOnlineStatus.setForeground(ACCENT_RED);
                lblOnlineStatus.setText("Lỗi: " + err);
                appendLog("[Online Lỗi] " + err);
            } catch (Exception ignored) {
            }
        } else {
            appendLog(line);
        }
    }

    /** Tìm và tải ảnh nền cục bộ từ songs/nen/<title>.(jpg|jpeg|png) trên luồng nền (không đơ UI). */
    private void loadLocalBackgroundAsync(String title) {
        final int bgReqId = bgLoadSeq.incrementAndGet();
        bgLoadedLocally = false;
        lyricsPanel.setBackgroundImage(null);
        if (title == null || title.isBlank()) return;
        new Thread(() -> {
            Path bgFile = findLocalBackgroundFile(title);
            if (bgFile == null) return;
            try {
                BufferedImage img = ImageIO.read(bgFile.toFile());
                if (img != null && bgLoadSeq.get() == bgReqId && songActive) {
                    bgLoadedLocally = true;
                    SwingUtilities.invokeLater(() -> {
                        if (bgLoadSeq.get() == bgReqId && songActive) {
                            lyricsPanel.setBackgroundImage(img);
                        }
                    });
                }
            } catch (IOException ignored) {
            }
        }, "ui-bg-local").start();
    }

    /** Giải mã ảnh nền Base64 gửi từ Server trên luồng nền (dùng cho Client LAN khi không có file cục bộ). */
    private void decodeRemoteBackgroundAsync(String base64, int bgReqId) {
        new Thread(() -> {
            if (bgLoadedLocally || bgLoadSeq.get() != bgReqId || !songActive) return;
            try {
                byte[] bytes = Base64.getDecoder().decode(base64);
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
                if (img != null && bgLoadSeq.get() == bgReqId && songActive && !bgLoadedLocally) {
                    SwingUtilities.invokeLater(() -> {
                        if (bgLoadSeq.get() == bgReqId && songActive && !bgLoadedLocally) {
                            lyricsPanel.setBackgroundImage(img);
                        }
                    });
                }
            } catch (Exception ignored) {
            }
        }, "ui-bg-remote").start();
    }

    private static Path findLocalBackgroundFile(String title) {
        if (title == null || title.isBlank()) return null;
        Path nenDir = Paths.get("songs", "nen");
        if (!Files.isDirectory(nenDir)) return null;
        String[] exts = {".jpg", ".jpeg", ".png"};
        for (String ext : exts) {
            Path direct = nenDir.resolve(title + ext);
            if (Files.isRegularFile(direct)) return direct;
        }
        try (Stream<Path> st = Files.list(nenDir)) {
            return st.filter(Files::isRegularFile)
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        int dot = name.lastIndexOf('.');
                        if (dot <= 0) return false;
                        String base = name.substring(0, dot);
                        String ext = name.substring(dot).toLowerCase();
                        return base.equalsIgnoreCase(title)
                                && (ext.equals(".jpg") || ext.equals(".jpeg") || ext.equals(".png"));
                    })
                    .findFirst()
                    .orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    /** Fallback đọc trực tiếp file songs/<title>.lrc cục bộ nếu có. */
    private boolean loadLocalLyricsFallback(String title) {
        if (title == null || title.isBlank()) return false;
        Path localLrc = Paths.get("songs", title + ".lrc");
        if (!Files.isRegularFile(localLrc)) return false;
        try {
            String content = Files.readString(localLrc, StandardCharsets.UTF_8);
            List<LyricLine> parsed = parseLrc(content);
            if (parsed.isEmpty()) return false;
            currentLyrics.clear();
            currentLyrics.addAll(parsed);
            firstLyricMs = findFirstRealLyricMs();
            return true;
        } catch (IOException ignored) {
            return false;
        }
    }

    /** Parse định dạng LRC ([mm:ss.xx] nội dung) thành danh sách sắp xếp tăng dần theo timestampMs. */
    static List<LyricLine> parseLrc(String content) {
        List<LyricLine> result = new ArrayList<>();
        if (content == null || content.isEmpty()) return result;
        if (content.startsWith("\uFEFF")) {
            content = content.substring(1);
        }
        String[] rawLines = content.split("\\r?\\n");
        for (String rawLine : rawLines) {
            Matcher m = LRC_TIME_PATTERN.matcher(rawLine);
            List<Long> timestamps = new ArrayList<>();
            int lastEnd = 0;
            while (m.find()) {
                long min = Long.parseLong(m.group(1));
                long sec = Long.parseLong(m.group(2));
                String frac = m.group(3);
                long fracMs = 0L;
                if (frac != null) {
                    if (frac.length() == 1) fracMs = Long.parseLong(frac) * 100L;
                    else if (frac.length() == 2) fracMs = Long.parseLong(frac) * 10L;
                    else fracMs = Long.parseLong(frac);
                }
                timestamps.add(min * 60_000L + sec * 1_000L + fracMs);
                lastEnd = m.end();
            }
            if (!timestamps.isEmpty()) {
                String text = rawLine.substring(lastEnd).trim();
                if (!text.isEmpty()) {
                    for (Long ts : timestamps) {
                        result.add(new LyricLine(ts, text));
                    }
                }
            }
        }
        result.sort(Comparator.comparingLong(a -> a.timestampMs));
        return result;
    }

    /** Tìm mốc thời gian của câu hát đầu tiên thực sự (bỏ qua dòng intro 00:00 hoặc bắt đầu bằng '~'). */
    private long findFirstRealLyricMs() {
        for (LyricLine line : currentLyrics) {
            String t = line.text == null ? "" : line.text.trim();
            if (line.timestampMs > 0L && !t.isEmpty() && !t.startsWith("~")) {
                return line.timestampMs;
            }
        }
        return -1L;
    }

    /** Tách danh sách [offset, length] từng khung JPEG (SOI 0xFF 0xD8 .. EOI 0xFF 0xD9) từ luồng MJPEG. */
    private static List<int[]> parseMjpegFrames(byte[] data) {
        List<int[]> frames = new ArrayList<>();
        if (data == null || data.length < 4) return frames;
        int start = -1;
        for (int i = 0; i < data.length - 1; i++) {
            int b0 = data[i] & 0xFF;
            int b1 = data[i + 1] & 0xFF;
            if (b0 == 0xFF && b1 == 0xD8) {
                if (start < 0) start = i;
            } else if (b0 == 0xFF && b1 == 0xD9 && start >= 0) {
                int len = (i + 2) - start;
                if (len > 128) {
                    frames.add(new int[]{start, len});
                }
                start = -1;
                i++;
            }
        }
        return frames;
    }

    /** Đồng bộ câu hát hiện tại, khung hình video, câu tiếp theo và đếm ngược 3 giây theo localPosBytes thực tế. */
    private void updateLyricsDisplay() {
        if (!songActive) return;
        long rawPosMs = Math.max(0, localPosBytes) / AudioConfig.BYTES_PER_MS;
        if (lyricsPanel.hasVideo()) {
            lyricsPanel.setVideoTimeMs(rawPosMs);
            lyricsPanel.setVideoOnlyTime(formatMs(rawPosMs));
            return;
        }
        if (currentLyrics.isEmpty()) return;

        long currentMs = Math.max(0L, rawPosMs + lyricsOffsetMs);
        int curIdx = -1;
        for (int i = 0; i < currentLyrics.size(); i++) {
            if (currentLyrics.get(i).timestampMs <= currentMs) {
                curIdx = i;
            } else {
                break;
            }
        }

        String mainLine;
        String nextLine;
        if (curIdx < 0) {
            LyricLine first = currentLyrics.get(0);
            mainLine = activeSongTitle.isEmpty() ? "~ Nhạc dạo ~" : ("~ " + activeSongTitle + " ~");
            nextLine = first.text;
        } else {
            LyricLine cur = currentLyrics.get(curIdx);
            mainLine = cur.text;
            nextLine = (curIdx + 1 < currentLyrics.size()) ? currentLyrics.get(curIdx + 1).text : "";
        }

        int countdownDots = 0;
        long targetFirstMs = firstLyricMs;
        if (targetFirstMs > 0L) {
            long remainMs = targetFirstMs - currentMs;
            if (remainMs > 2000L) {
                countdownDots = 3;
            } else if (remainMs > 1000L) {
                countdownDots = 2;
            } else if (remainMs > 0L) {
                countdownDots = 1;
            }
        }

        String timeText = formatMs(currentMs);
        if (lyricsOffsetMs != 0L) {
            timeText += String.format(" (%+.1fs)", lyricsOffsetMs / 1000.0);
        }
        lyricsPanel.setLyricsState(mainLine, nextLine, timeText, countdownDots);
    }

    private static String formatMs(long ms) {
        long totalSec = Math.max(0L, ms / 1000L);
        return String.format("%02d:%02d", totalSec / 60L, totalSec % 60L);
    }

    private void sendCommand(String cmd) {
        if (connected.get() && out != null) {
            out.println(cmd);
        }
    }

    private void toggleRecord() {
        if (recorder == null) {
            try {
                String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
                Path outPath = Paths.get("recordings", "karaoke_" + stamp + ".wav");
                recorder = new WavRecorder(outPath);
                recordBtn.setText("Đang ghi");
                recordBtn.setIcon(new VectorIcon(VectorIcon.Type.RECORD, 13, Color.WHITE));
                recordBtn.setAccentColor(ACCENT_RED);
                appendLog("[Ghi âm] Đang lưu bản phối -> " + outPath.toAbsolutePath());
            } catch (IOException ex) {
                appendLog("[Lỗi] Không thể bắt đầu ghi âm: " + ex.getMessage());
            }
        } else {
            stopRecording();
        }
    }

    private void stopRecording() {
        WavRecorder rec = recorder;
        recorder = null;
        if (rec != null) {
            try {
                rec.close();
                appendLog("[OK] Đã lưu bản ghi: " + rec.getOutputPath().toAbsolutePath());
            } catch (IOException ex) {
                appendLog("[Lỗi] Không thể lưu bản ghi: " + ex.getMessage());
            }
        }
        SwingUtilities.invokeLater(() -> {
            recordBtn.setText("Ghi âm");
            recordBtn.setIcon(new VectorIcon(VectorIcon.Type.RECORD, 13, ACCENT_RED));
            recordBtn.setAccentColor(BG_CARD_ALT);
        });
    }

    private void disconnect() {
        finalizeSongScoreIfAny(false);
        stopRecording();
        loadRequestSeq.incrementAndGet();
        localPlaying.set(false);
        localMusicPcm = null;
        localSongIdx = -1;
        localPosBytes = 0;
        songActive = false;
        activeLyricsSongIdx = -1;
        activeSongTitle = "";
        firstLyricMs = -1L;
        lyricsOffsetMs = 0L;
        bgLoadSeq.incrementAndGet();
        bgLoadedLocally = false;
        if (connected.compareAndSet(true, false)) {
            if (out != null)
                out.println("LEAVE");
        }
        closeResources();
        SwingUtilities.invokeLater(() -> {
            statusDot.setDotColor(ACCENT_RED);
            statusLabel.setText("Ngoại tuyến");
            statusLabel.setForeground(TEXT_MUTED);
            connectBtn.setText("KẾT NỐI");
            connectBtn.setAccentColor(ACCENT_PINK);
            connectBtn.setEnabled(true);
            hostField.setEnabled(true);
            nameField.setEnabled(true);
            roomField.setEnabled(true);
            passField.setEnabled(true);
            createRoomBtn.setEnabled(true);
            sessionToken = 0;
            setControlsEnabled(false);
            usersModel.clear();
            songsModel.clear();
            songIds.clear();
            librarySongs.clear();
            upNextQueue.clear();
            onlineModel.clear();
            lblOnlineStatus.setForeground(ACCENT_CYAN);
            lblOnlineStatus.setText("Nhập tên bài hát để tìm");
            currentLyrics.clear();
            lyricsPanel.clearVideo();
            lyricsPanel.setBackgroundImage(null);
            lyricsPanel.resetToIdle();
            rebuildSingersStrip();
            rebuildQueueUI();
            rebuildLibraryUI();
            nowPlayingTitle.setText(DEFAULT_SONG_TITLE);
            netStatsLabel.setText("Loss: 0.0%  |  Jitter: 0 ms  |  Buffer: 0");
            jitterBuffer.reset();
            visualizer.reset();
        });
    }

    private void closeResources() {
        try {
            if (mic != null)
                mic.close();
        } catch (Exception ignored) {
        }
        try {
            if (speaker != null)
                speaker.close();
        } catch (Exception ignored) {
        }
        try {
            if (udp != null)
                udp.close();
        } catch (Exception ignored) {
        }
        try {
            if (tcp != null)
                tcp.close();
        } catch (Exception ignored) {
        }
        mic = null;
        speaker = null;
        udp = null;
        tcp = null;
        out = null;
    }

    private void setControlsEnabled(boolean enabled) {
        updatePlaybackButtons(false, false);
        recordBtn.setEnabled(enabled);
        micBtn.setEnabled(enabled);
        musicSlider.setEnabled(enabled);
        vocalSlider.setEnabled(enabled);
        outputSlider.setEnabled(enabled);
        txtSearchOnline.setEnabled(enabled);
        btnSearchOnline.setEnabled(enabled);
    }

    /** Cập nhật trạng thái bật/khóa cho cụm nút Tạm dừng, Tiếp tục, Dừng theo trạng thái phát nhạc. */
    private void updatePlaybackButtons(boolean hasSong, boolean isPlaying) {
        boolean online = connected.get();
        pauseBtn.setEnabled(online && hasSong && isPlaying);
        resumeBtn.setEnabled(online && hasSong && !isPlaying);
        stopBtn.setEnabled(online && hasSong);
    }

    private void appendLog(String text) {
        logArea.append(text + "\n");
        logArea.setCaretPosition(logArea.getDocument().getLength());
    }

    private void showMicSettingsMenu() {
        JPopupMenu menu = new JPopupMenu();
        JMenuItem headerGain = new JMenuItem("Độ nhạy Micro (Gain):");
        headerGain.setEnabled(false);
        menu.add(headerGain);

        float[] gains = {1.0f, 1.5f, 2.0f, 2.5f};
        String[] gainLabels = {"1.0x (Gốc)", "1.5x (Mặc định)", "2.0x (Vừa)", "2.5x (To)"};
        for (int i = 0; i < gains.length; i++) {
            final float g = gains[i];
            JCheckBoxMenuItem item = new JCheckBoxMenuItem(gainLabels[i], Math.abs(micGain - g) < 0.05f);
            item.addActionListener(ev -> {
                micGain = g;
                appendLog("[Micro] Đã đặt độ nhạy mic: " + g + "x");
            });
            menu.add(item);
        }

        menu.addSeparator();
        JMenuItem headerDev = new JMenuItem("Thiết bị thu âm:");
        headerDev.setEnabled(false);
        menu.add(headerDev);

        DataLine.Info info = new DataLine.Info(TargetDataLine.class, AudioConfig.format());
        JCheckBoxMenuItem defaultItem = new JCheckBoxMenuItem("Mặc định hệ thống", selectedMicMixer == null);
        defaultItem.addActionListener(ev -> switchMicDevice(null));
        menu.add(defaultItem);

        for (Mixer.Info mi : AudioSystem.getMixerInfo()) {
            Mixer m = AudioSystem.getMixer(mi);
            if (m.isLineSupported(info)) {
                boolean isSelected = selectedMicMixer != null && selectedMicMixer.getName().equals(mi.getName());
                JCheckBoxMenuItem devItem = new JCheckBoxMenuItem(mi.getName(), isSelected);
                devItem.addActionListener(ev -> switchMicDevice(mi));
                menu.add(devItem);
            }
        }
        menu.show(micConfigBtn, 0, -menu.getPreferredSize().height);
    }

    private void switchMicDevice(Mixer.Info mixerInfo) {
        selectedMicMixer = mixerInfo;
        String devName = mixerInfo != null ? mixerInfo.getName() : "Mặc định hệ thống";
        if (!connected.get()) {
            appendLog("[Micro] Đã chọn thiết bị: " + devName);
            return;
        }
        TargetDataLine oldMic = mic;
        TargetDataLine newMic = openMic(mixerInfo);
        if (newMic != null) {
            mic = newMic;
            if (oldMic != null) {
                try { oldMic.close(); } catch (Exception ignored) {}
            }
            micBtn.setEnabled(true);
            updateMicButtonVisual(micOn.get());
            appendLog("[Micro] Đã chuyển sang: " + devName);
        } else {
            appendLog("[Lỗi] Không thể mở thiết bị micro: " + devName);
        }
    }

    private static TargetDataLine openMic(Mixer.Info mixerInfo) {
        try {
            AudioFormat fmt = AudioConfig.format();
            TargetDataLine line;
            if (mixerInfo != null) {
                Mixer mixer = AudioSystem.getMixer(mixerInfo);
                line = (TargetDataLine) mixer.getLine(new DataLine.Info(TargetDataLine.class, fmt));
            } else {
                line = AudioSystem.getTargetDataLine(fmt);
            }
            line.open(fmt, AudioConfig.FRAME_BYTES * 4);
            line.start();
            return line;
        } catch (Exception e) {
            return null;
        }
    }

    // --- Các kiểu dữ liệu danh sách bài hát & hàng chờ ---

    private void resetScoreTracking(String songTitle) {
        synchronized (scoreLock) {
            singTotalFrames = 0;
            singActiveFrames = 0;
            singAvgAmpSum = 0;
            scoringSongTitle = songTitle != null ? songTitle : "";
        }
    }

    private void recordVoiceFrameForScore(byte[] pcm, boolean isMicOn) {
        double avgAmp = 0;
        if (isMicOn && pcm != null && pcm.length >= 2) {
            long sum = 0;
            int samples = pcm.length / 2;
            for (int i = 0; i + 1 < pcm.length; i += 2) {
                short s = (short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8));
                sum += Math.abs((int) s);
            }
            avgAmp = (double) sum / samples;
        }
        synchronized (scoreLock) {
            singTotalFrames++;
            if (isMicOn && avgAmp > 80.0) {
                singActiveFrames++;
                singAvgAmpSum += avgAmp;
            }
        }
    }

    private void finalizeSongScoreIfAny(boolean showPopup) {
        String title;
        long total;
        long active;
        double ampSum;
        synchronized (scoreLock) {
            title = scoringSongTitle;
            total = singTotalFrames;
            active = singActiveFrames;
            ampSum = singAvgAmpSum;
            singTotalFrames = 0;
            singActiveFrames = 0;
            singAvgAmpSum = 0;
            scoringSongTitle = "";
        }
        if (title.isEmpty() || total < 100) return; // ít nhất ~2 giây phát nhạc

        int score;
        int activePercent = (int) Math.min(100, Math.round((active * 100.0) / total));
        if (active == 0) {
            score = 0;
        } else {
            double ratio = Math.min(1.0, (double) active / total);
            double meanAmp = ampSum / active;
            int ampBonus = meanAmp > 1500 ? 5 : (meanAmp > 600 ? 3 : 1);
            score = Math.min(100, (int) Math.round(62 + ratio * 33 + ampBonus));
        }

        final int finalScore = score;
        final int finalActivePct = activePercent;
        final String finalTitle = title;
        String acc = loggedInAccount;
        boolean hasAccount = acc != null && !acc.isBlank();

        SwingUtilities.invokeLater(() -> {
            appendLog("[Chấm điểm] '" + finalTitle + "' — " + finalScore + "/100 điểm");
            if (showPopup) {
                showScoreResultDialog(finalTitle, finalScore, finalActivePct, hasAccount);
            }
        });

        if (hasAccount) {
            String titleB64 = Base64.getEncoder().encodeToString(finalTitle.getBytes(StandardCharsets.UTF_8));
            new Thread(() -> {
                try {
                    sendQuickTcpRequest(Protocol.CMD_SCORE_ADD + " " + acc + " " + finalScore + " " + titleB64);
                } catch (IOException ignored) {
                }
            }, "ui-score-save").start();
        }
    }

    private void showScoreResultDialog(String songTitle, int score, int activePercent, boolean savedToAccount) {
        JDialog dialog = new JDialog(this, "Kết quả chấm điểm", false);
        dialog.setResizable(false);

        JPanel wrapper = new JPanel(new BorderLayout(0, 12));
        wrapper.setBackground(BG_DARK);
        wrapper.setBorder(new EmptyBorder(18, 22, 16, 22));

        String ratingText;
        Color ratingColor;
        if (score >= 90) {
            ratingText = "XUẤT SẮC";
            ratingColor = ACCENT_GREEN;
        } else if (score >= 75) {
            ratingText = "TUYỆT VỜI";
            ratingColor = ACCENT_CYAN;
        } else if (score >= 50) {
            ratingText = "KHÁ TỐT";
            ratingColor = ACCENT_PINK;
        } else {
            ratingText = "CẦN CỐ GẮNG";
            ratingColor = ACCENT_ORANGE;
        }

        JPanel head = new JPanel(new BorderLayout(0, 4));
        head.setOpaque(false);
        JLabel titleLbl = new JLabel("HOÀN THÀNH BÀI HÁT", SwingConstants.CENTER);
        titleLbl.setFont(new Font("Segoe UI", Font.BOLD, 13));
        titleLbl.setForeground(ACCENT_PINK);
        JLabel songLbl = new JLabel(songTitle, SwingConstants.CENTER);
        songLbl.setFont(new Font("Segoe UI", Font.BOLD, 15));
        songLbl.setForeground(TEXT_PRIMARY);
        head.add(titleLbl, BorderLayout.NORTH);
        head.add(songLbl, BorderLayout.SOUTH);
        wrapper.add(head, BorderLayout.NORTH);

        RoundedPanel scoreCard = new RoundedPanel(16, BG_CARD, new Color(ratingColor.getRed(), ratingColor.getGreen(), ratingColor.getBlue(), 110));
        scoreCard.setLayout(new BoxLayout(scoreCard, BoxLayout.Y_AXIS));
        scoreCard.setBorder(new EmptyBorder(16, 24, 16, 24));

        JLabel scoreLbl = new JLabel(score + " / 100", SwingConstants.CENTER);
        scoreLbl.setFont(new Font("Segoe UI", Font.BOLD, 38));
        scoreLbl.setForeground(ratingColor);
        scoreLbl.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel ratingLbl = new JLabel(ratingText, SwingConstants.CENTER);
        ratingLbl.setFont(new Font("Segoe UI", Font.BOLD, 14));
        ratingLbl.setForeground(ratingColor);
        ratingLbl.setAlignmentX(Component.CENTER_ALIGNMENT);

        String singerName = loggedInAccount != null ? loggedInAccount : nameField.getText().trim();
        JLabel detailLbl = new JLabel("Ca sĩ: " + singerName + "  •  Thời lượng hát: " + activePercent + "%", SwingConstants.CENTER);
        detailLbl.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        detailLbl.setForeground(TEXT_SECONDARY);
        detailLbl.setAlignmentX(Component.CENTER_ALIGNMENT);

        JLabel saveLbl = new JLabel(savedToAccount
                ? ("Đã lưu điểm vào lịch sử tài khoản " + loggedInAccount)
                : "Đăng nhập Tài khoản để lưu lại bảng điểm", SwingConstants.CENTER);
        saveLbl.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        saveLbl.setForeground(savedToAccount ? ACCENT_GREEN : TEXT_MUTED);
        saveLbl.setAlignmentX(Component.CENTER_ALIGNMENT);

        scoreCard.add(scoreLbl);
        scoreCard.add(Box.createVerticalStrut(4));
        scoreCard.add(ratingLbl);
        scoreCard.add(Box.createVerticalStrut(10));
        scoreCard.add(detailLbl);
        scoreCard.add(Box.createVerticalStrut(6));
        scoreCard.add(saveLbl);
        wrapper.add(scoreCard, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        footer.setOpaque(false);
        final int[] remainSec = {6};
        NeonButton closeBtn = new NeonButton("Đóng (6s)", ACCENT_CYAN);
        closeBtn.setForeground(new Color(10, 18, 28));
        Timer autoCloseTimer = new Timer(1000, null);
        autoCloseTimer.addActionListener(e -> {
            remainSec[0]--;
            if (remainSec[0] <= 0) {
                autoCloseTimer.stop();
                dialog.dispose();
            } else {
                closeBtn.setText("Đóng (" + remainSec[0] + "s)");
            }
        });
        closeBtn.addActionListener(e -> {
            autoCloseTimer.stop();
            dialog.dispose();
        });
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                autoCloseTimer.stop();
            }
        });
        footer.add(closeBtn);
        wrapper.add(footer, BorderLayout.SOUTH);

        dialog.setContentPane(wrapper);
        dialog.pack();
        dialog.setMinimumSize(new Dimension(380, dialog.getHeight()));
        dialog.setLocationRelativeTo(this);
        autoCloseTimer.start();
        dialog.setVisible(true);
    }

    private static final class SongEntry {
        final int songId;
        final String title;

        SongEntry(int songId, String title) {
            this.songId = songId;
            this.title = title;
        }
    }

    private static final class QueueEntry {
        final int songId;
        final String title;
        final boolean playing;

        QueueEntry(int songId, String title, boolean playing) {
            this.songId = songId;
            this.title = title;
            this.playing = playing;
        }
    }

    static final class HistoryEntry {
        final String title;
        final String time;
        final int score;

        HistoryEntry(String title, String time, int score) {
            this.title = title;
            this.time = time;
            this.score = score;
        }
    }

    private static final class HistoryCellRenderer extends JPanel implements ListCellRenderer<HistoryEntry> {
        private final JLabel titleLbl = new JLabel();
        private final JLabel timeLbl = new JLabel();
        private final JLabel scoreLbl = new JLabel();

        HistoryCellRenderer() {
            setLayout(new BorderLayout(8, 0));
            setBorder(new EmptyBorder(6, 10, 6, 10));
            setOpaque(true);
            titleLbl.setFont(new Font("Segoe UI", Font.BOLD, 12));
            titleLbl.setForeground(TEXT_PRIMARY);
            timeLbl.setFont(new Font("Consolas", Font.PLAIN, 10));
            timeLbl.setForeground(TEXT_MUTED);
            scoreLbl.setFont(new Font("Segoe UI", Font.BOLD, 12));

            JPanel left = new JPanel(new BorderLayout(0, 2));
            left.setOpaque(false);
            left.add(titleLbl, BorderLayout.NORTH);
            left.add(timeLbl, BorderLayout.SOUTH);
            add(left, BorderLayout.CENTER);
            add(scoreLbl, BorderLayout.EAST);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends HistoryEntry> list, HistoryEntry value,
                                                      int index, boolean isSelected, boolean cellHasFocus) {
            setBackground(isSelected ? new Color(0, 229, 255, 36) : new Color(21, 24, 40));
            titleLbl.setText(value.title);
            timeLbl.setText(value.time);
            scoreLbl.setText(value.score + " điểm");
            if (value.score >= 85) {
                scoreLbl.setForeground(ACCENT_GREEN);
            } else if (value.score >= 65) {
                scoreLbl.setForeground(ACCENT_CYAN);
            } else {
                scoreLbl.setForeground(ACCENT_ORANGE);
            }
            return this;
        }
    }

    static final class FriendEntry {
        final String name;
        final boolean online;
        final String room;

        FriendEntry(String name, boolean online, String room) {
            this.name = name;
            this.online = online;
            this.room = room;
        }
    }

    private static final class FriendCellRenderer extends JPanel implements ListCellRenderer<FriendEntry> {
        private final StatusDot dot = new StatusDot(TEXT_MUTED, 8);
        private final JLabel nameLbl = new JLabel();
        private final JLabel stateLbl = new JLabel();

        FriendCellRenderer() {
            setLayout(new BorderLayout(8, 0));
            setBorder(new EmptyBorder(6, 10, 6, 10));
            setOpaque(true);
            nameLbl.setFont(new Font("Segoe UI", Font.BOLD, 12));
            nameLbl.setForeground(TEXT_PRIMARY);
            stateLbl.setFont(new Font("Segoe UI", Font.PLAIN, 11));

            JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
            left.setOpaque(false);
            left.add(dot);
            left.add(nameLbl);
            add(left, BorderLayout.WEST);
            add(stateLbl, BorderLayout.EAST);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends FriendEntry> list, FriendEntry value,
                                                      int index, boolean isSelected, boolean cellHasFocus) {
            setBackground(isSelected ? new Color(0, 229, 255, 36) : new Color(21, 24, 40));
            dot.setDotColor(value.online ? ACCENT_GREEN : TEXT_MUTED);
            nameLbl.setText(value.name);
            if (value.online) {
                stateLbl.setForeground(ACCENT_CYAN);
                stateLbl.setText("Online  •  Phòng: " + value.room);
            } else {
                stateLbl.setForeground(TEXT_MUTED);
                stateLbl.setText("Ngoại tuyến");
            }
            return this;
        }
    }

    static final class OnlineSongItem {
        final String videoId;
        final String duration;
        final String title;
        final String thumbUrl;

        OnlineSongItem(String videoId, String duration, String title, String thumbUrl) {
            this.videoId = videoId;
            this.duration = duration;
            this.title = title;
            this.thumbUrl = thumbUrl;
        }
    }

    private static final class OnlineSongCellRenderer extends JPanel implements ListCellRenderer<OnlineSongItem> {
        private final JLabel titleLbl = new JLabel();
        private final JLabel durLbl = new JLabel();
        private final JLabel addLbl = new JLabel("+");
        private boolean isSelected;

        OnlineSongCellRenderer() {
            setLayout(new BorderLayout(8, 0));
            setBorder(new EmptyBorder(6, 10, 6, 10));
            setOpaque(true);
            titleLbl.setFont(new Font("Segoe UI", Font.PLAIN, 12));
            titleLbl.setForeground(TEXT_PRIMARY);
            durLbl.setFont(new Font("Consolas", Font.PLAIN, 11));
            durLbl.setForeground(TEXT_MUTED);
            addLbl.setFont(new Font("Segoe UI", Font.BOLD, 14));
            addLbl.setForeground(ACCENT_CYAN);

            JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
            right.setOpaque(false);
            right.add(durLbl);
            right.add(addLbl);
            add(titleLbl, BorderLayout.CENTER);
            add(right, BorderLayout.EAST);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends OnlineSongItem> list, OnlineSongItem value,
                                                      int index, boolean isSelected, boolean cellHasFocus) {
            this.isSelected = isSelected;
            setBackground(isSelected ? new Color(0, 229, 255, 36) : new Color(21, 24, 40));
            titleLbl.setText(value.title);
            durLbl.setText(value.duration);
            return this;
        }
    }

    static final class LyricLine {
        final long timestampMs;
        final String text;

        LyricLine(long timestampMs, String text) {
            this.timestampMs = timestampMs;
            this.text = text;
        }
    }

    // --- Dòng tương tác trong danh sách BÀI TIẾP THEO ---

    private class QueueRowPanel extends JPanel {
        private final boolean playing;
        private boolean hovered = false;
        private final JPanel actionBox = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));

        QueueRowPanel(int index, QueueEntry entry, boolean playing) {
            this.playing = playing;
            setLayout(new BorderLayout(8, 0));
            setOpaque(false);
            setBorder(new EmptyBorder(6, 10, 6, 8));
            setPreferredSize(new Dimension(0, 40));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText(entry.title);

            JLabel indexLbl = new JLabel(String.format("%02d", index + 1));
            indexLbl.setFont(new Font("Consolas", Font.BOLD, 11));
            indexLbl.setForeground(playing ? ACCENT_CYAN : TEXT_MUTED);
            add(indexLbl, BorderLayout.WEST);

            JLabel titleLbl = new JLabel(playing ? (entry.title + "  [Đang phát]") : entry.title);
            titleLbl.setFont(new Font("Segoe UI", playing ? Font.BOLD : Font.PLAIN, 13));
            titleLbl.setForeground(playing ? ACCENT_CYAN : TEXT_PRIMARY);
            add(titleLbl, BorderLayout.CENTER);

            actionBox.setOpaque(false);
            MiniIconButton playRowBtn = new MiniIconButton(
                    new VectorIcon(VectorIcon.Type.PLAY, 11, Color.WHITE),
                    new Color(0, 229, 255, 190), ACCENT_CYAN, "Phát ngay");
            playRowBtn.addActionListener(e -> playQueuedSong(index));
            actionBox.add(playRowBtn);

            // Không hiển thị nút Xóa đối với bài hát đang có trạng thái [Đang phát]
            final MiniIconButton removeRowBtn;
            if (!playing) {
                removeRowBtn = new MiniIconButton(
                        new VectorIcon(VectorIcon.Type.REMOVE, 11, Color.WHITE),
                        new Color(255, 71, 87, 175), ACCENT_RED, "Xóa khỏi hàng chờ");
                removeRowBtn.addActionListener(e -> removeQueuedSong(index));
                actionBox.add(removeRowBtn);
            } else {
                removeRowBtn = null;
            }
            actionBox.setVisible(false);
            add(actionBox, BorderLayout.EAST);

            MouseAdapter hoverHandler = new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    setHovered(true);
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    Point pt = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), QueueRowPanel.this);
                    if (!contains(pt)) {
                        setHovered(false);
                    }
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getComponent() != removeRowBtn && e.getComponent() != playRowBtn) {
                        playQueuedSong(index);
                    }
                }
            };

            addMouseListener(hoverHandler);
            indexLbl.addMouseListener(hoverHandler);
            titleLbl.addMouseListener(hoverHandler);
            actionBox.addMouseListener(hoverHandler);
            playRowBtn.addMouseListener(hoverHandler);
            if (removeRowBtn != null) {
                removeRowBtn.addMouseListener(hoverHandler);
            }
        }

        private void setHovered(boolean h) {
            if (this.hovered != h) {
                this.hovered = h;
                actionBox.setVisible(h);
                revalidate();
                repaint();
            }
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (hovered) {
                g2.setColor(new Color(0, 229, 255, 34));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
                g2.setColor(new Color(0, 229, 255, 110));
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
            } else if (playing) {
                g2.setColor(new Color(0, 229, 255, 22));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
                g2.setColor(new Color(0, 229, 255, 75));
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
            } else {
                g2.setColor(new Color(255, 255, 255, 8));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    // --- Dòng tương tác trong danh sách THƯ VIỆN BÀI HÁT ---

    private class LibraryRowPanel extends JPanel {
        private boolean hovered = false;
        private final JLabel noteIconLbl;
        private final MiniIconButton addBtn;

        LibraryRowPanel(SongEntry entry) {
            setLayout(new BorderLayout(8, 0));
            setOpaque(false);
            setBorder(new EmptyBorder(6, 10, 6, 8));
            setPreferredSize(new Dimension(0, 38));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText("Bấm để thêm '" + entry.title + "' vào Bài tiếp theo");

            noteIconLbl = new JLabel(new VectorIcon(VectorIcon.Type.MUSIC, 13, TEXT_MUTED));
            add(noteIconLbl, BorderLayout.WEST);

            JLabel titleLbl = new JLabel(entry.title);
            titleLbl.setFont(new Font("Segoe UI", Font.PLAIN, 13));
            titleLbl.setForeground(TEXT_PRIMARY);
            add(titleLbl, BorderLayout.CENTER);

            addBtn = new MiniIconButton(
                    new VectorIcon(VectorIcon.Type.PLUS, 12, Color.WHITE),
                    ACCENT_PINK, ACCENT_PINK.brighter(), "Thêm vào Bài tiếp theo");
            addBtn.addActionListener(e -> addToQueue(entry.songId, entry.title));
            addBtn.setVisible(false);
            add(addBtn, BorderLayout.EAST);

            MouseAdapter hoverHandler = new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    setHovered(true);
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    Point pt = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), LibraryRowPanel.this);
                    if (!contains(pt)) {
                        setHovered(false);
                    }
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getComponent() != addBtn) {
                        addToQueue(entry.songId, entry.title);
                    }
                }
            };

            addMouseListener(hoverHandler);
            noteIconLbl.addMouseListener(hoverHandler);
            titleLbl.addMouseListener(hoverHandler);
            addBtn.addMouseListener(hoverHandler);
        }

        private void setHovered(boolean h) {
            if (this.hovered != h) {
                this.hovered = h;
                noteIconLbl.setIcon(new VectorIcon(VectorIcon.Type.MUSIC, 13, h ? ACCENT_PINK : TEXT_MUTED));
                addBtn.setVisible(h);
                revalidate();
                repaint();
            }
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            if (hovered) {
                g2.setColor(new Color(255, 46, 147, 34));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
                g2.setColor(new Color(255, 46, 147, 115));
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
            } else {
                g2.setColor(new Color(255, 255, 255, 8));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    // --- UI Helpers ---

    private static JTextField createStyledField(String text, int cols) {
        JTextField f = new JTextField(text, cols);
        f.setBackground(BG_CARD_ALT);
        f.setForeground(TEXT_PRIMARY);
        f.setCaretColor(ACCENT_CYAN);
        f.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        f.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_INPUT),
                new EmptyBorder(6, 10, 6, 10)));
        return f;
    }

    private static JPasswordField createStyledPasswordField(int cols) {
        JPasswordField f = new JPasswordField(cols);
        f.setBackground(BG_CARD_ALT);
        f.setForeground(TEXT_PRIMARY);
        f.setCaretColor(ACCENT_CYAN);
        f.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        f.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_INPUT),
                new EmptyBorder(6, 10, 6, 10)));
        return f;
    }

    private static JLabel createIconMutedLabel(String text, Icon icon) {
        JLabel l = new JLabel(text, icon, SwingConstants.LEFT);
        l.setIconTextGap(5);
        l.setForeground(TEXT_SECONDARY);
        l.setFont(new Font("Segoe UI", Font.BOLD, 12));
        return l;
    }

    private static void styleList(JList<String> list) {
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setBackground(BG_INNER);
        list.setForeground(TEXT_PRIMARY);
        list.setSelectionBackground(new Color(255, 46, 147, 90));
        list.setSelectionForeground(Color.WHITE);
        list.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        list.setFixedCellHeight(32);
    }

    private static JScrollPane wrapScroll(Component c) {
        JScrollPane sp = new JScrollPane(c);
        sp.setBorder(BorderFactory.createLineBorder(new Color(38, 45, 72)));
        sp.setBackground(BG_INNER);
        sp.getViewport().setBackground(BG_INNER);
        sp.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        sp.getVerticalScrollBar().setPreferredSize(new Dimension(7, 0));
        sp.getVerticalScrollBar().setUI(new DarkScrollBarUI());
        return sp;
    }

    private static JScrollPane wrapScrollBorderless(Component c) {
        JScrollPane sp = new JScrollPane(c);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.setBackground(BG_INNER);
        sp.getViewport().setBackground(BG_INNER);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        sp.getVerticalScrollBar().setPreferredSize(new Dimension(7, 0));
        sp.getVerticalScrollBar().setUI(new DarkScrollBarUI());
        sp.getHorizontalScrollBar().setPreferredSize(new Dimension(0, 0));
        return sp;
    }

    private static void styleSlider(JSlider slider, Color fillColor) {
        slider.setOpaque(false);
        slider.setUI(new BasicSliderUI(slider) {
            @Override
            public void paintTrack(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int cy = trackRect.y + trackRect.height / 2;
                g2.setColor(BG_CARD_ALT);
                g2.fillRoundRect(trackRect.x, cy - 3, trackRect.width, 6, 6, 6);
                int fillW = thumbRect.x + thumbRect.width / 2 - trackRect.x;
                g2.setColor(slider.isEnabled() ? fillColor : new Color(80, 88, 114));
                g2.fillRoundRect(trackRect.x, cy - 3, Math.max(0, fillW), 6, 6, 6);
                g2.dispose();
            }

            @Override
            public void paintThumb(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(slider.isEnabled() ? Color.WHITE : TEXT_MUTED);
                g2.fillOval(thumbRect.x + 2, thumbRect.y + 4, 12, 12);
                g2.dispose();
            }
        });
    }

    // --- Custom Vector Icon bằng Graphics2D (KHÔNG dùng emoji Unicode) ---

    static class VectorIcon implements Icon {
        enum Type {
            MIC, MIC_OFF, DOOR, PLUS, USER, USERS, PLAY, PAUSE, STOP, RECORD, REMOVE, REFRESH, MUSIC, VOCAL
        }

        private final Type type;
        private final int size;
        private final Color color;

        VectorIcon(Type type, int size, Color color) {
            this.type = type;
            this.size = size;
            this.color = color;
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g2.translate(x, y);

            float s = size;
            float strokeW = Math.max(1.4f, s * 0.11f);
            g2.setColor(color);
            g2.setStroke(new BasicStroke(strokeW, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

            switch (type) {
                case MIC:
                case MIC_OFF:
                    drawMic(g2, s, type == Type.MIC_OFF);
                    break;
                case DOOR:
                    g2.draw(new RoundRectangle2D.Float(s * 0.18f, s * 0.10f, s * 0.64f, s * 0.82f, s * 0.14f, s * 0.14f));
                    g2.fill(new Ellipse2D.Float(s * 0.60f, s * 0.48f, s * 0.12f, s * 0.12f));
                    break;
                case PLUS:
                    g2.draw(new Line2D.Float(s * 0.50f, s * 0.18f, s * 0.50f, s * 0.82f));
                    g2.draw(new Line2D.Float(s * 0.18f, s * 0.50f, s * 0.82f, s * 0.50f));
                    break;
                case USER:
                    g2.draw(new Ellipse2D.Float(s * 0.30f, s * 0.12f, s * 0.40f, s * 0.40f));
                    g2.draw(new Arc2D.Float(s * 0.14f, s * 0.56f, s * 0.72f, s * 0.56f, 0, 180, Arc2D.OPEN));
                    break;
                case USERS:
                    g2.draw(new Ellipse2D.Float(s * 0.18f, s * 0.16f, s * 0.32f, s * 0.32f));
                    g2.draw(new Arc2D.Float(s * 0.06f, s * 0.54f, s * 0.56f, s * 0.48f, 0, 180, Arc2D.OPEN));
                    g2.draw(new Ellipse2D.Float(s * 0.54f, s * 0.22f, s * 0.26f, s * 0.26f));
                    g2.draw(new Arc2D.Float(s * 0.48f, s * 0.56f, s * 0.44f, s * 0.40f, 0, 145, Arc2D.OPEN));
                    break;
                case PLAY:
                    Path2D tri = new Path2D.Float();
                    tri.moveTo(s * 0.24f, s * 0.14f);
                    tri.lineTo(s * 0.84f, s * 0.50f);
                    tri.lineTo(s * 0.24f, s * 0.86f);
                    tri.closePath();
                    g2.fill(tri);
                    break;
                case PAUSE:
                    g2.fill(new RoundRectangle2D.Float(s * 0.20f, s * 0.15f, s * 0.22f, s * 0.70f, 2.5f, 2.5f));
                    g2.fill(new RoundRectangle2D.Float(s * 0.58f, s * 0.15f, s * 0.22f, s * 0.70f, 2.5f, 2.5f));
                    break;
                case STOP:
                    g2.fill(new RoundRectangle2D.Float(s * 0.18f, s * 0.18f, s * 0.64f, s * 0.64f, s * 0.18f, s * 0.18f));
                    break;
                case RECORD:
                    g2.draw(new Ellipse2D.Float(s * 0.12f, s * 0.12f, s * 0.76f, s * 0.76f));
                    g2.fill(new Ellipse2D.Float(s * 0.30f, s * 0.30f, s * 0.40f, s * 0.40f));
                    break;
                case REMOVE:
                    g2.draw(new Line2D.Float(s * 0.22f, s * 0.22f, s * 0.78f, s * 0.78f));
                    g2.draw(new Line2D.Float(s * 0.78f, s * 0.22f, s * 0.22f, s * 0.78f));
                    break;
                case REFRESH:
                    g2.draw(new Arc2D.Float(s * 0.15f, s * 0.15f, s * 0.70f, s * 0.70f, 35, 290, Arc2D.OPEN));
                    Path2D arrow = new Path2D.Float();
                    arrow.moveTo(s * 0.66f, s * 0.12f);
                    arrow.lineTo(s * 0.88f, s * 0.24f);
                    arrow.lineTo(s * 0.65f, s * 0.34f);
                    g2.draw(arrow);
                    break;
                case MUSIC:
                    g2.draw(new Line2D.Float(s * 0.36f, s * 0.72f, s * 0.36f, s * 0.22f));
                    g2.draw(new Line2D.Float(s * 0.80f, s * 0.64f, s * 0.80f, s * 0.14f));
                    g2.draw(new Line2D.Float(s * 0.36f, s * 0.22f, s * 0.80f, s * 0.14f));
                    g2.fill(new Ellipse2D.Float(s * 0.16f, s * 0.62f, s * 0.24f, s * 0.20f));
                    g2.fill(new Ellipse2D.Float(s * 0.60f, s * 0.54f, s * 0.24f, s * 0.20f));
                    break;
                case VOCAL:
                    g2.draw(new Line2D.Float(s * 0.18f, s * 0.38f, s * 0.18f, s * 0.62f));
                    g2.draw(new Line2D.Float(s * 0.40f, s * 0.18f, s * 0.40f, s * 0.82f));
                    g2.draw(new Line2D.Float(s * 0.62f, s * 0.28f, s * 0.62f, s * 0.72f));
                    g2.draw(new Line2D.Float(s * 0.84f, s * 0.42f, s * 0.84f, s * 0.58f));
                    break;
            }
            g2.dispose();
        }

        private static void drawMic(Graphics2D g2, float s, boolean muted) {
            g2.fill(new RoundRectangle2D.Float(s * 0.35f, s * 0.10f, s * 0.30f, s * 0.46f, s * 0.30f, s * 0.30f));
            g2.draw(new Arc2D.Float(s * 0.22f, s * 0.28f, s * 0.56f, s * 0.42f, 180, 180, Arc2D.OPEN));
            g2.draw(new Line2D.Float(s * 0.50f, s * 0.70f, s * 0.50f, s * 0.88f));
            g2.draw(new Line2D.Float(s * 0.32f, s * 0.88f, s * 0.68f, s * 0.88f));
            if (muted) {
                g2.draw(new Line2D.Float(s * 0.16f, s * 0.16f, s * 0.84f, s * 0.84f));
            }
        }
    }

    // --- Custom Swing Components ---

    static class LogoBadgePanel extends JPanel {
        LogoBadgePanel() {
            setOpaque(false);
            setPreferredSize(new Dimension(38, 38));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            GradientPaint gp = new GradientPaint(0, 0, ACCENT_PINK, getWidth(), getHeight(), ACCENT_PURPLE);
            g2.setPaint(gp);
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 12, 12));
            g2.setColor(new Color(255, 255, 255, 55));
            g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, 12, 12));

            VectorIcon micIcon = new VectorIcon(VectorIcon.Type.MIC, 20, Color.WHITE);
            micIcon.paintIcon(this, g2, (getWidth() - 20) / 2, (getHeight() - 20) / 2);
            g2.dispose();
        }
    }

    static class StatusDot extends JComponent {
        private Color color;
        private final int diameter;

        StatusDot(Color color) {
            this(color, 9);
        }

        StatusDot(Color color, int diameter) {
            this.color = color;
            this.diameter = diameter;
            setOpaque(false);
            setPreferredSize(new Dimension(diameter + 4, diameter + 4));
        }

        void setDotColor(Color color) {
            this.color = color;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 70));
            g2.fillOval(0, 0, diameter + 4, diameter + 4);
            g2.setColor(color);
            g2.fillOval(2, 2, diameter, diameter);
            g2.dispose();
        }
    }

    static class CountBadge extends JLabel {
        private final Color accent;

        CountBadge(String text, Color accent) {
            super(text, SwingConstants.CENTER);
            this.accent = accent;
            setFont(new Font("Segoe UI", Font.BOLD, 11));
            setForeground(accent);
            setBorder(new EmptyBorder(2, 8, 2, 8));
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 34));
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
            g2.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 95));
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, getHeight(), getHeight());
            g2.dispose();
            super.paintComponent(g);
        }
    }

    static class RoundedPanel extends JPanel {
        private final int radius;
        private final Color bg;
        private final Color borderColor;

        RoundedPanel(int radius, Color bg) {
            this(radius, bg, BORDER_SUBTLE);
        }

        RoundedPanel(int radius, Color bg, Color borderColor) {
            this.radius = radius;
            this.bg = bg;
            this.borderColor = borderColor;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(bg);
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), radius, radius));
            g2.setColor(borderColor);
            g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, radius, radius));
            g2.dispose();
            super.paintComponent(g);
        }
    }

    static class NeonButton extends JButton {
        private Color accent;
        private boolean hovered = false;

        NeonButton(String text, Color accent) {
            this(text, accent, null);
        }

        NeonButton(String text, Color accent, Icon icon) {
            super(text, icon);
            this.accent = accent;
            setIconTextGap(7);
            setFont(new Font("Segoe UI", Font.BOLD, 12));
            setForeground(Color.WHITE);
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(new EmptyBorder(7, 14, 7, 16));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hovered = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hovered = false;
                    repaint();
                }
            });
        }

        void setAccentColor(Color c) {
            this.accent = c;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Color base = isEnabled() ? (hovered ? accent.brighter() : accent) : new Color(40, 46, 66);
            g2.setColor(base);
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 12, 12));
            if (accent.equals(BG_CARD_ALT)) {
                g2.setColor(new Color(255, 255, 255, hovered && isEnabled() ? 45 : 22));
                g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, 12, 12));
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    static class MiniIconButton extends JButton {
        private final Color normalBg;
        private final Color hoverBg;
        private boolean hovered = false;

        MiniIconButton(Icon icon, Color normalBg, Color hoverBg, String tooltip) {
            super(icon);
            this.normalBg = normalBg;
            this.hoverBg = hoverBg;
            setToolTipText(tooltip);
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setPreferredSize(new Dimension(26, 26));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hovered = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hovered = false;
                    repaint();
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(hovered ? hoverBg : normalBg);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 8, 8);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /**
     * Khung hiển thị LYRICS đồng bộ thời gian thực với hiệu ứng trôi lên (slide-up 60fps ease-out).
     */
    static class LyricsPanel extends JPanel {
        private static final String IDLE_MAIN = "Sẵn sàng hòa giọng";
        private static final String IDLE_NEXT = "Chọn bài hát để chạy lời đồng bộ theo nhạc nền";
        private static final String NO_LYRICS_MAIN = "Chưa có lời cho bài hát này";
        private static final String NO_LYRICS_NEXT = "Bạn vẫn có thể hát theo nhạc nền bình thường";
        private static final long ANIM_DURATION_MS = 320L;

        private String exitingText = "";
        private String mainText = IDLE_MAIN;
        private String nextText = IDLE_NEXT;
        private boolean activeLyric = false;
        private int countdownDots = 0;

        private boolean animating = false;
        private long animStartNanos = 0L;
        private float animProgress = 1f;

        private BufferedImage backgroundImage;
        private BufferedImage scaledBgCache;
        private int cachedBgW = -1;
        private int cachedBgH = -1;

        private byte[] videoData;
        private List<int[]> videoFrames;
        private int videoFps = 8;
        private int lastDecodedFrameIdx = -1;
        private BufferedImage currentVideoFrame;

        private final JLabel timeLabel = new JLabel("");
        private final Timer animTimer;
        private java.util.function.LongConsumer offsetListener;

        LyricsPanel() {
            setOpaque(false);
            setLayout(new BorderLayout());
            setBorder(new EmptyBorder(12, 18, 12, 18));

            JPanel header = new JPanel(new BorderLayout());
            header.setOpaque(false);
            JLabel lbl = new JLabel("LYRICS");
            lbl.setFont(new Font("Segoe UI", Font.BOLD, 11));
            lbl.setForeground(ACCENT_PINK);
            header.add(lbl, BorderLayout.WEST);

            JPanel rightHeader = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 2));
            rightHeader.setOpaque(false);
            JButton minusBtn = createTinyOffsetBtn("-0.5s");
            JButton plusBtn = createTinyOffsetBtn("+0.5s");
            minusBtn.addActionListener(e -> {
                if (offsetListener != null) offsetListener.accept(-500L);
            });
            plusBtn.addActionListener(e -> {
                if (offsetListener != null) offsetListener.accept(500L);
            });
            rightHeader.add(minusBtn);
            rightHeader.add(plusBtn);
            timeLabel.setFont(new Font("Consolas", Font.BOLD, 11));
            timeLabel.setForeground(ACCENT_CYAN);
            rightHeader.add(timeLabel);
            rightHeader.add(new StatusDot(ACCENT_PINK, 6));
            rightHeader.add(new StatusDot(ACCENT_PURPLE, 6));
            rightHeader.add(new StatusDot(ACCENT_CYAN, 6));
            header.add(rightHeader, BorderLayout.EAST);
            add(header, BorderLayout.NORTH);

            JPanel center = new JPanel() {
                @Override
                protected void paintComponent(Graphics g) {
                    super.paintComponent(g);
                    paintLyricsCanvas((Graphics2D) g, getWidth(), getHeight());
                }
            };
            center.setOpaque(false);
            add(center, BorderLayout.CENTER);

            animTimer = new Timer(16, e -> {
                if (!animating) {
                    ((Timer) e.getSource()).stop();
                    return;
                }
                float elapsedMs = (System.nanoTime() - animStartNanos) / 1_000_000f;
                animProgress = Math.min(1f, elapsedMs / ANIM_DURATION_MS);
                if (animProgress >= 1f) {
                    animating = false;
                    exitingText = "";
                    ((Timer) e.getSource()).stop();
                }
                repaint();
            });
        }

        void setOffsetListener(java.util.function.LongConsumer listener) {
            this.offsetListener = listener;
        }

        private static JButton createTinyOffsetBtn(String text) {
            JButton b = new JButton(text);
            b.setFont(new Font("Consolas", Font.BOLD, 10));
            b.setForeground(TEXT_SECONDARY);
            b.setBackground(BG_CARD_ALT);
            b.setFocusPainted(false);
            b.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(new Color(255, 255, 255, 30)),
                    new EmptyBorder(1, 5, 1, 5)));
            b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            return b;
        }

        void setVideoFrames(byte[] data, List<int[]> frames, int fps) {
            stopAnimation();
            this.videoData = data;
            this.videoFrames = frames;
            this.videoFps = Math.max(1, fps);
            this.lastDecodedFrameIdx = -1;
            this.currentVideoFrame = decodeVideoFrame(0);
            this.lastDecodedFrameIdx = 0;
            this.mainText = "";
            this.nextText = "";
            this.countdownDots = 0;
            this.activeLyric = false;
            repaint();
        }

        void clearVideo() {
            this.videoData = null;
            this.videoFrames = null;
            this.lastDecodedFrameIdx = -1;
            this.currentVideoFrame = null;
            repaint();
        }

        boolean hasVideo() {
            return videoData != null && videoFrames != null && !videoFrames.isEmpty();
        }

        void setVideoTimeMs(long ms) {
            if (!hasVideo()) return;
            int idx = (int) Math.max(0, Math.min(videoFrames.size() - 1, (ms * videoFps) / 1000L));
            if (idx != lastDecodedFrameIdx) {
                BufferedImage img = decodeVideoFrame(idx);
                if (img != null) {
                    currentVideoFrame = img;
                    lastDecodedFrameIdx = idx;
                    repaint();
                }
            }
        }

        void setVideoOnlyTime(String formattedTime) {
            if (formattedTime != null && !formattedTime.equals(timeLabel.getText())) {
                timeLabel.setText(formattedTime);
            }
        }

        private BufferedImage decodeVideoFrame(int idx) {
            if (videoData == null || videoFrames == null || idx < 0 || idx >= videoFrames.size()) return null;
            int[] span = videoFrames.get(idx);
            try {
                return ImageIO.read(new ByteArrayInputStream(videoData, span[0], span[1]));
            } catch (IOException e) {
                return null;
            }
        }

        void setBackgroundImage(BufferedImage img) {
            this.backgroundImage = img;
            this.scaledBgCache = null;
            this.cachedBgW = -1;
            this.cachedBgH = -1;
            repaint();
        }

        boolean hasBackgroundImage() {
            return backgroundImage != null;
        }

        private void paintLyricsCanvas(Graphics g, int w, int h) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);

            // Chừa lề tổng 48px (24px mỗi bên) và ép mọi câu hát hiển thị trên 1 hàng duy nhất
            int maxLineW = Math.max(140, w - 48);
            boolean hasNext = nextText != null && !nextText.isEmpty();
            boolean hasPhoto = backgroundImage != null;
            boolean showCountdown = activeLyric && countdownDots > 0 && mainText != null && !mainText.isEmpty();

            float dotSize = 15f;
            float dotGap = 10f;
            float dotsToTextGap = 15f; // Chấm cuối cùng cách mép trái dòng chữ chính 15px (14-16px)
            float dotsBlockW = showCountdown ? (countdownDots * dotSize + (countdownDots - 1) * dotGap) : 0f;
            int maxMainW = showCountdown
                    ? Math.max(120, w - 32 - (int) Math.ceil(dotsBlockW + dotsToTextGap))
                    : maxLineW;

            float e = animating ? easeOutCubic(animProgress) : 1f;

            // Câu chính: tự co cỡ chữ từ tối đa 24pt xuống tối thiểu 13pt để nằm gọn trên 1 hàng duy nhất
            float targetMainSize = computeSingleLineFitSize(g2, mainText, activeLyric ? 24 : 19, 13, Font.BOLD, maxMainW);
            // Câu kế tiếp: tự co cỡ chữ từ tối đa 15pt xuống tối thiểu 11pt để nằm gọn trên 1 hàng duy nhất
            float targetNextSize = computeSingleLineFitSize(g2, nextText, 15, 11, Font.PLAIN, maxLineW);
            float activeSize = animating
                    ? lerp(Math.min(targetNextSize + 1f, targetMainSize), targetMainSize, e)
                    : targetMainSize;

            // Đặt cụm lời hát xuống khu vực 1/3 phía dưới khung LYRICS (~24-28px cách mép dưới) để không che mặt ca sĩ
            float gapMainNext = Math.max(30f, Math.min(38f, h * 0.14f));
            float centerY;
            float nextCenterY;
            if (activeLyric || hasPhoto) {
                nextCenterY = h - 20f; // LyricsPanel có bottom padding 12px -> câu kế tiếp cách mép dưới ~26px
                centerY = hasNext ? (nextCenterY - gapMainNext) : (h - 34f);
            } else {
                centerY = hasNext ? (h * 0.45f) : (h * 0.50f);
                nextCenterY = Math.min(h - 18f, centerY + gapMainNext);
            }
            float travelDist = Math.max(30f, nextCenterY - centerY);

            // 1. Câu cũ (vừa hát xong): trôi nhẹ lên trên & mờ dần về 0 trên 1 hàng duy nhất
            if (animating && exitingText != null && !exitingText.isEmpty()) {
                float exitAlpha = (1f - e) * 0.72f;
                if (exitAlpha > 0.01f) {
                    float exitBaseSize = computeSingleLineFitSize(g2, exitingText, 24, 13, Font.BOLD, maxLineW);
                    float exitSize = lerp(exitBaseSize, Math.max(12f, exitBaseSize * 0.86f), e);
                    Font exitFont = new Font("Segoe UI", Font.BOLD, Math.round(exitSize));
                    float exitY = lerp(centerY, centerY - travelDist * 0.95f, e);
                    Color exitColor = blendColor(TEXT_PRIMARY, TEXT_MUTED, e);
                    drawOutlinedLine(g2, exitingText, exitFont, exitColor, exitAlpha, false, hasPhoto, w, exitY);
                }
            }

            // 2. Câu mới (đang hát): từ vị trí dòng dưới trôi mượt lên cụm đáy, lớn dần với viền neon hồng-xanh
            Font activeFont = new Font("Segoe UI", Font.BOLD, Math.max(13, Math.round(activeSize)));
            float activeY = animating ? lerp(nextCenterY, centerY, e) : centerY;
            float activeAlpha = animating ? lerp(0.55f, 1.0f, e) : 1.0f;
            Color activeColor = activeLyric
                    ? (animating ? blendColor(TEXT_MUTED, Color.WHITE, e) : Color.WHITE)
                    : TEXT_PRIMARY;

            if (showCountdown) {
                FontMetrics fmActive = g2.getFontMetrics(activeFont);
                float mainLw = fmActive.stringWidth(mainText);
                // Căn giữa dòng chính, đồng thời đẩy nhẹ sang phải nếu cần để cụm 3 chấm bên trái không bao giờ tràn mép
                float minTextX = 14f + dotsBlockW + dotsToTextGap;
                float textX = Math.max(minTextX, (w - mainLw) / 2f);
                float dotsStartX = textX - dotsToTextGap - dotsBlockW;
                drawCountdownDots(g2, dotsStartX, activeY, countdownDots, dotSize, dotGap);
                drawOutlinedLineAt(g2, mainText, activeFont, activeColor, activeAlpha, activeLyric, hasPhoto, textX, activeY);
            } else {
                drawOutlinedLine(g2, mainText, activeFont, activeColor, activeAlpha, activeLyric, hasPhoto, w, activeY);
            }

            // 3. Câu kế tiếp (chuẩn bị hát): hiện mượt ở phía dưới câu chính trên 1 hàng duy nhất
            if (hasNext) {
                Font nextFont = new Font("Segoe UI", Font.PLAIN, Math.round(targetNextSize));
                float nextY = animating ? lerp(nextCenterY + travelDist * 0.50f, nextCenterY, e) : nextCenterY;
                float nextAlpha = animating ? lerp(0.0f, 0.92f, e) : 0.92f;
                Color nextColor = hasPhoto ? new Color(228, 236, 252) : TEXT_MUTED;
                if (nextAlpha > 0.01f) {
                    drawOutlinedLine(g2, nextText, nextFont, nextColor, nextAlpha, false, true, w, nextY);
                }
            }

            g2.dispose();
        }

        /** Vẽ 1..3 chấm tròn xanh dương sáng nằm ngang hàng (căn giữa dọc) bên trái dòng lời chính. */
        private static void drawCountdownDots(Graphics2D g2, float startX, float centerY, int count,
                                              float dotSize, float dotGap) {
            float dotY = centerY - dotSize / 2f;
            Color dotBlue = new Color(30, 144, 255); // #1E90FF xanh dương sáng
            Color glowBlue = new Color(56, 182, 255);
            Stroke oldStroke = g2.getStroke();

            for (int i = 0; i < count; i++) {
                float dx = startX + i * (dotSize + dotGap);

                // Quầng phát sáng xanh dương bên ngoài
                g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.42f));
                g2.setColor(glowBlue);
                g2.fill(new Ellipse2D.Float(dx - 4f, dotY - 4f, dotSize + 8f, dotSize + 8f));

                // Viền tối mảnh giúp chấm tròn nổi rõ ngay cả trên vùng ảnh sáng
                g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.85f));
                g2.setColor(new Color(10, 14, 26));
                g2.setStroke(new BasicStroke(1.8f));
                g2.draw(new Ellipse2D.Float(dx, dotY, dotSize, dotSize));

                // Lõi chấm xanh dương sáng
                g2.setComposite(AlphaComposite.SrcOver);
                g2.setColor(dotBlue);
                g2.fill(new Ellipse2D.Float(dx, dotY, dotSize, dotSize));

                // Điểm sáng nhẹ ở tâm tạo độ bóng nổi khối
                g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.72f));
                g2.setColor(new Color(210, 238, 255));
                g2.fill(new Ellipse2D.Float(dx + 3.8f, dotY + 3.2f, 4.8f, 4.8f));
            }
            g2.setStroke(oldStroke);
            g2.setComposite(AlphaComposite.SrcOver);
        }

        /**
         * Vẽ chữ căn giữa 1 hàng bằng GlyphVector.getOutline(...) với viền neon (câu chính) hoặc viền tối mảnh (câu phụ).
         */
        private static void drawOutlinedLine(Graphics2D g2, String text, Font font, Color fillColor,
                                             float alpha, boolean neonOutline, boolean darkOutline,
                                             int width, float centerY) {
            if (text == null || text.isEmpty() || alpha <= 0.01f) return;
            g2.setFont(font);
            FontMetrics fm = g2.getFontMetrics();
            float lx = (width - fm.stringWidth(text)) / 2f;
            drawOutlinedLineAt(g2, text, font, fillColor, alpha, neonOutline, darkOutline, lx, centerY);
        }

        private static void drawOutlinedLineAt(Graphics2D g2, String text, Font font, Color fillColor,
                                               float alpha, boolean neonOutline, boolean darkOutline,
                                               float lx, float centerY) {
            if (text == null || text.isEmpty() || alpha <= 0.01f) return;
            g2.setFont(font);
            FontMetrics fm = g2.getFontMetrics();
            float baselineY = centerY - fm.getHeight() / 2f + fm.getAscent();
            float lw = fm.stringWidth(text);

            GlyphVector gv = font.layoutGlyphVector(
                    g2.getFontRenderContext(), text.toCharArray(), 0, text.length(), Font.LAYOUT_LEFT_TO_RIGHT);
            Shape outline = gv.getOutline(lx, baselineY);
            Stroke oldStroke = g2.getStroke();

            if (neonOutline) {
                GradientPaint neonGrad = new GradientPaint(
                        lx, baselineY, ACCENT_PINK,
                        lx + Math.max(1f, lw), baselineY, ACCENT_CYAN);

                // Bóng tối nhẹ bên dưới giúp viền neon tách bạch trên vùng ảnh sáng
                g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1f, alpha * 0.45f)));
                g2.setColor(new Color(8, 10, 18));
                g2.setStroke(new BasicStroke(5.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.draw(gv.getOutline(lx, baselineY + 1.5f));

                // Lớp phát sáng ngoài (outer glow neon hồng -> xanh cyan, alpha ~110)
                g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1f, alpha * (110f / 255f))));
                g2.setPaint(neonGrad);
                g2.setStroke(new BasicStroke(4.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.draw(outline);

                // Lớp viền neon sắc nét (gradient hồng #FF2E93 -> xanh cyan #00E5FF)
                g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1f, alpha * 0.96f)));
                g2.setPaint(neonGrad);
                g2.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.draw(outline);

                // Lớp chữ trắng sáng sắc nét bên trong
                g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.max(0f, Math.min(1f, alpha))));
                g2.setColor(fillColor);
                g2.fill(outline);
            } else {
                if (darkOutline) {
                    // Ánh cyan nhẹ giúp câu kế tiếp hài hòa với phong cách Dark Neon
                    g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1f, alpha * 0.22f)));
                    g2.setColor(ACCENT_CYAN);
                    g2.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g2.draw(outline);

                    // Viền tối mảnh sắc nét (alpha ~180, nét 1.5f) để nổi rõ trên nền ảnh sáng
                    g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1f, alpha * (180f / 255f))));
                    g2.setColor(new Color(10, 12, 20));
                    g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g2.draw(outline);
                }
                g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.max(0f, Math.min(1f, alpha))));
                g2.setColor(fillColor);
                g2.fill(outline);
            }

            g2.setStroke(oldStroke);
            g2.setComposite(AlphaComposite.SrcOver);
        }

        private static float computeSingleLineFitSize(Graphics2D g2, String text, int maxSize, int minSize,
                                                      int style, int maxWidth) {
            if (text == null || text.isEmpty()) return maxSize;
            int size = maxSize;
            while (size > minSize) {
                Font f = new Font("Segoe UI", style, size);
                FontMetrics fm = g2.getFontMetrics(f);
                if (fm.stringWidth(text) <= maxWidth) break;
                size--;
            }
            return size;
        }

        private static float easeOutCubic(float t) {
            float inv = 1f - Math.max(0f, Math.min(1f, t));
            return 1f - inv * inv * inv;
        }

        private static float lerp(float a, float b, float t) {
            return a + (b - a) * t;
        }

        private static Color blendColor(Color a, Color b, float t) {
            float clamped = Math.max(0f, Math.min(1f, t));
            int r = Math.round(a.getRed() + (b.getRed() - a.getRed()) * clamped);
            int g = Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * clamped);
            int bl = Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * clamped);
            return new Color(r, g, bl);
        }

        void setLyricsState(String main, String next, String formattedTime, int dots) {
            String safeMain = (main == null || main.isBlank()) ? IDLE_MAIN : main;
            String safeNext = next == null ? "" : next;
            int safeDots = Math.max(0, Math.min(3, dots));
            if (formattedTime != null && !formattedTime.equals(timeLabel.getText())) {
                timeLabel.setText(formattedTime);
            }

            boolean mainChanged = !safeMain.equals(this.mainText);
            boolean nextChanged = !safeNext.equals(this.nextText);
            boolean dotsChanged = (safeDots != this.countdownDots);
            boolean wasActive = this.activeLyric;

            if (mainChanged) {
                this.exitingText = wasActive ? this.mainText : "";
                this.mainText = safeMain;
                this.nextText = safeNext;
                this.countdownDots = safeDots;
                this.activeLyric = true;
                this.animStartNanos = System.nanoTime();
                this.animProgress = 0f;
                this.animating = true;
                animTimer.start();
                repaint();
            } else if (nextChanged || dotsChanged || !wasActive) {
                this.nextText = safeNext;
                this.countdownDots = safeDots;
                this.activeLyric = true;
                repaint();
            }
        }

        void setLoadingLyrics() {
            stopAnimation();
            this.mainText = "Đang tải lời bài hát...";
            this.nextText = "";
            this.countdownDots = 0;
            this.activeLyric = false;
            this.timeLabel.setText("");
            repaint();
        }

        void setNoLyrics() {
            stopAnimation();
            if (hasVideo()) {
                this.mainText = "";
                this.nextText = "";
            } else {
                this.mainText = NO_LYRICS_MAIN;
                this.nextText = NO_LYRICS_NEXT;
            }
            this.countdownDots = 0;
            this.activeLyric = false;
            this.timeLabel.setText("");
            repaint();
        }

        void resetToIdle() {
            stopAnimation();
            this.mainText = IDLE_MAIN;
            this.nextText = IDLE_NEXT;
            this.countdownDots = 0;
            this.activeLyric = false;
            this.timeLabel.setText("");
            repaint();
        }

        int getCountdownDots() {
            return countdownDots;
        }

        private void stopAnimation() {
            animTimer.stop();
            this.animating = false;
            this.animProgress = 1f;
            this.exitingText = "";
        }

        String getMainText() {
            return mainText;
        }

        String getNextText() {
            return nextText;
        }

        private BufferedImage getScaledCoverBg(int w, int h) {
            BufferedImage src = this.backgroundImage;
            if (src == null || w <= 0 || h <= 0) return null;
            if (scaledBgCache != null && cachedBgW == w && cachedBgH == h) {
                return scaledBgCache;
            }
            int imgW = src.getWidth();
            int imgH = src.getHeight();
            if (imgW <= 0 || imgH <= 0) return null;

            // Vẽ ảnh theo kiểu Cover (Aspect Fill) phủ kín 100% khung, lệch nhẹ lên trên để không cắt đầu/mặt ca sĩ
            double scale = Math.max((double) w / imgW, (double) h / imgH);
            int drawW = (int) Math.ceil(imgW * scale);
            int drawH = (int) Math.ceil(imgH * scale);
            int drawX = (w - drawW) / 2;
            int drawY = (h - drawH) / 3;

            BufferedImage cache = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            Graphics2D cg = cache.createGraphics();
            cg.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            cg.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            cg.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            cg.drawImage(src, drawX, drawY, drawW, drawH, null);
            cg.dispose();

            scaledBgCache = cache;
            cachedBgW = w;
            cachedBgH = h;
            return cache;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();
            RoundRectangle2D.Float cardShape = new RoundRectangle2D.Float(0, 0, w, h, 18, 18);

            BufferedImage vidFrame = this.currentVideoFrame;
            if (vidFrame != null) {
                Shape oldClip = g2.getClip();
                g2.setClip(cardShape);
                g2.setColor(BG_DARK);
                g2.fillRect(0, 0, w, h);
                int vw = vidFrame.getWidth();
                int vh = vidFrame.getHeight();
                if (vw > 0 && vh > 0) {
                    double scale = Math.min((double) w / vw, (double) h / vh);
                    int drawW = (int) Math.round(vw * scale);
                    int drawH = (int) Math.round(vh * scale);
                    int drawX = (w - drawW) / 2;
                    int drawY = (h - drawH) / 2;
                    g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                    g2.drawImage(vidFrame, drawX, drawY, drawW, drawH, null);
                }
                g2.setClip(oldClip);
                g2.setColor(new Color(0, 229, 255, 85));
                g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, 18, 18));
            } else {
                BufferedImage coverBg = getScaledCoverBg(w, h);
                if (coverBg != null) {
                    Shape oldClip = g2.getClip();
                    g2.setClip(cardShape);
                    g2.drawImage(coverBg, 0, 0, null);
                    // Lớp phủ nhẹ phía trên giữ ảnh sáng rõ + dải gradient tối dịu ở 1/3 đáy để lời nổi bật
                    g2.setColor(new Color(13, 15, 23, 62));
                    g2.fillRect(0, 0, w, h);
                    int gradStartY = (int) (h * 0.45f);
                    GradientPaint bottomScrim = new GradientPaint(
                            0, gradStartY, new Color(11, 13, 21, 0),
                            0, h, new Color(11, 13, 21, 145));
                    g2.setPaint(bottomScrim);
                    g2.fillRect(0, gradStartY, w, h - gradStartY);
                    g2.setClip(oldClip);
                    g2.setColor(new Color(255, 46, 147, 78));
                    g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, 18, 18));
                } else {
                    GradientPaint bg = new GradientPaint(0, 0, new Color(15, 18, 32), w, h, new Color(25, 16, 40));
                    g2.setPaint(bg);
                    g2.fill(cardShape);
                    g2.setColor(new Color(255, 46, 147, 50));
                    g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, 18, 18));
                }
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    static class VisualizerPanel extends JPanel {
        private final float[] bars = new float[24];

        VisualizerPanel() {
            setOpaque(false);
            Timer timer = new Timer(45, e -> {
                for (int i = 0; i < bars.length; i++) {
                    bars[i] *= 0.82f;
                }
                repaint();
            });
            timer.start();
        }

        void pushAudio(byte[] pcm) {
            int step = Math.max(2, (pcm.length / 2) / bars.length * 2);
            for (int i = 0; i < bars.length; i++) {
                int idx = i * step;
                if (idx + 1 < pcm.length) {
                    short s = (short) ((pcm[idx] & 0xFF) | (pcm[idx + 1] << 8));
                    float level = Math.min(1f, Math.abs(s) / 14000f);
                    if (level > bars[i])
                        bars[i] = level;
                }
            }
        }

        void reset() {
            Arrays.fill(bars, 0f);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();
            g2.setColor(new Color(18, 22, 36));
            g2.fill(new RoundRectangle2D.Float(0, 0, w, h, 10, 10));

            int padY = Math.max(3, Math.min(6, h / 6));
            int maxBarH = Math.max(4, h - padY * 2);
            int minBarH = Math.max(3, Math.min(5, maxBarH / 4));

            int gap = 4;
            int barW = Math.max(3, (w - 16 - (bars.length - 1) * gap) / bars.length);
            int totalW = bars.length * barW + (bars.length - 1) * gap;
            int startX = (w - totalW) / 2;
            for (int i = 0; i < bars.length; i++) {
                int barH = Math.max(minBarH, Math.min(maxBarH, Math.round(minBarH + bars[i] * (maxBarH - minBarH))));
                int x = startX + i * (barW + gap);
                int y = (h - barH) / 2;
                int arc = Math.min(barW, barH);
                GradientPaint gp = new GradientPaint(x, y, ACCENT_PINK, x, y + barH, ACCENT_CYAN);
                g2.setPaint(gp);
                g2.fill(new RoundRectangle2D.Float(x, y, barW, barH, arc, arc));
            }
            g2.dispose();
        }
    }

    static class ScrollableListPanel extends JPanel implements Scrollable {
        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 24;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 80;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    static class DarkScrollBarUI extends BasicScrollBarUI {
        @Override
        protected void configureScrollBarColors() {
            this.trackColor = BG_INNER;
            this.thumbColor = new Color(56, 65, 96);
        }

        @Override
        protected JButton createDecreaseButton(int orientation) {
            return createZeroButton();
        }

        @Override
        protected JButton createIncreaseButton(int orientation) {
            return createZeroButton();
        }

        private static JButton createZeroButton() {
            JButton btn = new JButton();
            btn.setPreferredSize(new Dimension(0, 0));
            btn.setMinimumSize(new Dimension(0, 0));
            btn.setMaximumSize(new Dimension(0, 0));
            return btn;
        }

        @Override
        protected void paintTrack(Graphics g, JComponent c, Rectangle trackBounds) {
            g.setColor(BG_INNER);
            g.fillRect(trackBounds.x, trackBounds.y, trackBounds.width, trackBounds.height);
        }

        @Override
        protected void paintThumb(Graphics g, JComponent c, Rectangle thumbBounds) {
            if (thumbBounds.isEmpty() || !scrollbar.isEnabled()) return;
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(isDragging ? ACCENT_CYAN : new Color(62, 72, 108));
            g2.fillRoundRect(thumbBounds.x + 1, thumbBounds.y + 1,
                    Math.max(2, thumbBounds.width - 2), Math.max(2, thumbBounds.height - 2), 6, 6);
            g2.dispose();
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
            } catch (Exception ignored) {
            }
            new KaraokeClientUI().setVisible(true);
        });
    }
}
