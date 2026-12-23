package karaoke;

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
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Giao diện đồ họa Java Swing Dark Neon Studio cho Karaoke Client.
 */
public class KaraokeClientUI extends JFrame {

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
    private final JSlider musicSlider = new JSlider(0, 100, 80);
    private final JLabel musicValueLabel = new JLabel("80%");
    private final JSlider vocalSlider = new JSlider(0, 100, 80);
    private final JLabel vocalValueLabel = new JLabel("80%");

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
    private final AtomicBoolean connected = new AtomicBoolean(false);
    private final AtomicBoolean micOn = new AtomicBoolean(true);
    private final JitterBuffer jitterBuffer = new JitterBuffer();
    private volatile byte[] localMusicPcm;
    private volatile int localSongIdx = -1;
    private volatile int localPosBytes = 0;
    private final AtomicBoolean localPlaying = new AtomicBoolean(false);
    private volatile WavRecorder recorder;
    private volatile float musicVolume = 0.8f;
    private volatile float vocalVolume = 0.8f;

    // Số thứ tự tải trước nhạc nền để tránh gói tải cũ ghi đè bài mới
    private final AtomicInteger loadRequestSeq = new AtomicInteger(0);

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

        // Thẻ dưới: THƯ VIỆN BÀI HÁT (đã bỏ 2 nút Refresh và Sing This ở dưới cùng)
        RoundedPanel libraryCard = new RoundedPanel(18, BG_CARD);
        libraryCard.setLayout(new BorderLayout(0, 10));
        libraryCard.setBorder(new EmptyBorder(13, 14, 13, 14));

        JPanel libraryHeader = new JPanel(new BorderLayout());
        libraryHeader.setOpaque(false);
        JLabel libraryTitle = new JLabel("THƯ VIỆN BÀI HÁT");
        libraryTitle.setFont(new Font("Segoe UI", Font.BOLD, 12));
        libraryTitle.setForeground(ACCENT_PINK);
        libraryHeader.add(libraryTitle, BorderLayout.WEST);
        libraryHeader.add(libraryCountBadge, BorderLayout.EAST);
        libraryCard.add(libraryHeader, BorderLayout.NORTH);

        libraryListPanel.setLayout(new BoxLayout(libraryListPanel, BoxLayout.Y_AXIS));
        libraryListPanel.setBackground(BG_INNER);
        libraryListPanel.setBorder(new EmptyBorder(6, 6, 6, 6));
        libraryCard.add(wrapScroll(libraryListPanel), BorderLayout.CENTER);
        leftPanel.add(libraryCard);

        return leftPanel;
    }

    private JComponent buildCenterStage() {
        RoundedPanel stageCard = new RoundedPanel(20, BG_CARD);
        stageCard.setLayout(new BorderLayout(0, 12));
        stageCard.setBorder(new EmptyBorder(16, 18, 16, 18));

        // Phần đầu: Pill thông số mạng tiếng Anh + Tiêu đề bài hát cỡ lớn
        JPanel stageTop = new JPanel();
        stageTop.setLayout(new BoxLayout(stageTop, BoxLayout.Y_AXIS));
        stageTop.setOpaque(false);

        JPanel pillWrap = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        pillWrap.setOpaque(false);
        RoundedPanel netPill = new RoundedPanel(20, BG_INNER, new Color(0, 229, 255, 65));
        netPill.setLayout(new BorderLayout());
        netPill.setBorder(new EmptyBorder(5, 16, 5, 18));
        netStatsLabel.setFont(new Font("Consolas", Font.PLAIN, 12));
        netStatsLabel.setForeground(ACCENT_CYAN);
        netStatsLabel.setBorder(new EmptyBorder(0, 4, 0, 6));
        netPill.add(netStatsLabel, BorderLayout.CENTER);
        pillWrap.add(netPill);
        stageTop.add(pillWrap);

        stageTop.add(Box.createVerticalStrut(10));

        nowPlayingTitle.setFont(new Font("Segoe UI", Font.BOLD, 25));
        nowPlayingTitle.setForeground(TEXT_PRIMARY);
        nowPlayingTitle.setAlignmentX(Component.CENTER_ALIGNMENT);
        JPanel titleWrap = new JPanel(new BorderLayout());
        titleWrap.setOpaque(false);
        titleWrap.add(nowPlayingTitle, BorderLayout.CENTER);
        stageTop.add(titleWrap);

        stageCard.add(stageTop, BorderLayout.NORTH);

        // Khung giữa: LỜI BÀI HÁT
        stageCard.add(lyricsPanel, BorderLayout.CENTER);

        // Hàng chia đôi phía dưới: chính xác ~40% trái (MIC) / ~60% phải (SÂN KHẤU TRỰC TIẾP)
        // Bên trái (~40%): MIC (không có icon micro ở góc phải)
        RoundedPanel micCard = new RoundedPanel(16, BG_INNER, new Color(255, 255, 255, 22));
        micCard.setLayout(new BorderLayout(0, 8));
        micCard.setBorder(new EmptyBorder(10, 12, 10, 12));
        JLabel micTitle = new JLabel("MIC");
        micTitle.setFont(new Font("Segoe UI", Font.BOLD, 11));
        micTitle.setForeground(ACCENT_CYAN);
        micCard.add(micTitle, BorderLayout.NORTH);
        micCard.add(visualizer, BorderLayout.CENTER);

        // Bên phải (~60%): SÂN KHẤU TRỰC TIẾP (dùng RoundedPanel thay cho TitledBorder cũ)
        RoundedPanel logCard = new RoundedPanel(16, BG_INNER, new Color(255, 255, 255, 22));
        logCard.setLayout(new BorderLayout(0, 8));
        logCard.setBorder(new EmptyBorder(10, 12, 10, 12));
        JLabel logTitle = new JLabel("SÂN KHẤU TRỰC TIẾP");
        logTitle.setFont(new Font("Segoe UI", Font.BOLD, 11));
        logTitle.setForeground(TEXT_MUTED);
        logCard.add(logTitle, BorderLayout.NORTH);

        logArea.setEditable(false);
        logArea.setLineWrap(true);
        logArea.setWrapStyleWord(true);
        logArea.setFont(new Font("Consolas", Font.PLAIN, 12));
        logArea.setBackground(BG_INNER);
        logArea.setForeground(new Color(205, 215, 240));
        logArea.setBorder(new EmptyBorder(2, 2, 2, 2));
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
        bottomSplit.setPreferredSize(new Dimension(0, 178));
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

        // Cụm phải: Mic: BẬT, thanh trượt Nhạc, thanh trượt Giọng
        JPanel audioControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        audioControls.setOpaque(false);
        audioControls.add(micBtn);

        JLabel musicLabel = createIconMutedLabel("Nhạc", new VectorIcon(VectorIcon.Type.MUSIC, 14, ACCENT_PINK));
        audioControls.add(musicLabel);
        styleSlider(musicSlider, ACCENT_PINK);
        musicSlider.setPreferredSize(new Dimension(102, 26));
        musicValueLabel.setForeground(ACCENT_PINK);
        musicValueLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
        musicValueLabel.setPreferredSize(new Dimension(36, 20));
        audioControls.add(musicSlider);
        audioControls.add(musicValueLabel);

        JLabel vocalLabel = createIconMutedLabel("Giọng", new VectorIcon(VectorIcon.Type.VOCAL, 14, ACCENT_CYAN));
        audioControls.add(vocalLabel);
        styleSlider(vocalSlider, ACCENT_CYAN);
        vocalSlider.setPreferredSize(new Dimension(102, 26));
        vocalValueLabel.setForeground(ACCENT_CYAN);
        vocalValueLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
        vocalValueLabel.setPreferredSize(new Dimension(36, 20));
        audioControls.add(vocalSlider);
        audioControls.add(vocalValueLabel);

        bottomBar.add(audioControls, BorderLayout.EAST);
        return bottomBar;
    }

    private void initListeners() {
        roomsBtn.addActionListener(e -> showRoomConfigDialog(false));
        createRoomBtn.addActionListener(e -> showRoomConfigDialog(true));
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

        micBtn.addActionListener(e -> {
            if (mic == null) {
                appendLog("Không tìm thấy micro.");
                return;
            }
            boolean on = !micOn.get();
            micOn.set(on);
            updateMicButtonVisual(on);
        });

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

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                disconnect();
                dispose();
                System.exit(0);
            }
        });

        new Timer(500, e -> {
            if (connected.get()) {
                netStatsLabel.setText(String.format("Loss: %.1f%%  |  Jitter: %d ms  |  Buffer: %d",
                        jitterBuffer.getPacketLossPercent(),
                        jitterBuffer.getJitterMs(),
                        jitterBuffer.getBufferSize()));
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
                BufferedReader in = new BufferedReader(
                        new InputStreamReader(tcp.getInputStream(), StandardCharsets.UTF_8));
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

                mic = openMic();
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
                        }
                    }
                    byte[] voiceFrame = jitterBuffer.poll();
                    if (musicFrame != null || voiceFrame != null) {
                        byte[] mixed = AudioConfig.mixAndScale(
                                musicFrame, Math.round(musicVolume * 100),
                                voiceFrame, Math.round(vocalVolume * 100));
                        speaker.write(mixed, 0, mixed.length);
                        visualizer.pushAudio(mixed);
                        WavRecorder rec = recorder;
                        if (rec != null) {
                            try {
                                rec.writeFrame(mixed);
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

        if (mic != null) {
            Thread micTx = new Thread(() -> {
                byte[] frame = new byte[AudioConfig.FRAME_BYTES];
                int seq = 1;
                long t0 = System.currentTimeMillis();
                try {
                    while (connected.get() && !udp.isClosed()) {
                        int n = 0;
                        while (n < frame.length) {
                            int r = mic.read(frame, n, frame.length - n);
                            if (r <= 0)
                                break;
                            n += r;
                        }
                        if (n < frame.length)
                            break;
                        if (micOn.get()) {
                            byte[] data = new AudioPacket(clientId, sessionToken, seq++,
                                    (int) (System.currentTimeMillis() - t0), frame.clone()).toBytes();
                            udp.send(new DatagramPacket(data, data.length, serverAddr, AudioConfig.UDP_PORT));
                        }
                    }
                } catch (IOException ignored) {
                }
            }, "ui-mic-tx");
            micTx.setDaemon(true);
            micTx.start();
        }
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
            String[] p = line.substring(5).split("\\s+", 3);
            int songIdx = Integer.parseInt(p[0]);
            int size = Integer.parseInt(p[1]);
            String title = p.length > 2 ? p[2] : "";
            final int reqId = loadRequestSeq.incrementAndGet();
            localPlaying.set(false);
            localMusicPcm = null;
            localSongIdx = -1;
            localPosBytes = 0;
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
                } else {
                    localPosBytes = pcm.length;
                    localPlaying.set(false);
                }
            }
        } else if (line.startsWith("NOW ")) {
            String song = line.substring(4);
            if ("(none)".equals(song)) {
                localPlaying.set(false);
                nowPlayingTitle.setText(DEFAULT_SONG_TITLE);
                appendLog("[Dừng] Không có bài hát đang phát.");
            } else {
                nowPlayingTitle.setText(song);
                appendLog("[Phát] Đang phát: " + song);
            }
        } else if (line.startsWith("PAUSED ")) {
            localPlaying.set(false);
            String song = line.substring(7);
            nowPlayingTitle.setText(song + " (Tạm dừng)");
            appendLog("[Tạm dừng] " + song);
        } else if (line.startsWith("RESUMED ")) {
            String song = line.substring(8);
            nowPlayingTitle.setText(song);
            appendLog("[Tiếp tục] " + song);
        } else {
            appendLog(line);
        }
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
        stopRecording();
        loadRequestSeq.incrementAndGet();
        localPlaying.set(false);
        localMusicPcm = null;
        localSongIdx = -1;
        localPosBytes = 0;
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
        pauseBtn.setEnabled(enabled);
        resumeBtn.setEnabled(enabled);
        stopBtn.setEnabled(enabled);
        recordBtn.setEnabled(enabled);
        micBtn.setEnabled(enabled);
        musicSlider.setEnabled(enabled);
        vocalSlider.setEnabled(enabled);
    }

    private void appendLog(String text) {
        logArea.append(text + "\n");
        logArea.setCaretPosition(logArea.getDocument().getLength());
    }

    private static TargetDataLine openMic() {
        try {
            AudioFormat fmt = AudioConfig.format();
            TargetDataLine line = AudioSystem.getTargetDataLine(fmt);
            line.open(fmt, AudioConfig.FRAME_BYTES * 4);
            line.start();
            return line;
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] scaleVolume(byte[] pcm, float gain) {
        if (gain >= 0.99f)
            return pcm;
        byte[] out = new byte[pcm.length];
        for (int i = 0; i < pcm.length; i += 2) {
            short s = (short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8));
            int scaled = Math.round(s * gain);
            if (scaled > 32767)
                scaled = 32767;
            else if (scaled < -32768)
                scaled = -32768;
            out[i] = (byte) (scaled & 0xFF);
            out[i + 1] = (byte) ((scaled >> 8) & 0xFF);
        }
        return out;
    }

    // --- Các kiểu dữ liệu danh sách bài hát & hàng chờ ---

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
            MiniIconButton removeRowBtn = new MiniIconButton(
                    new VectorIcon(VectorIcon.Type.REMOVE, 11, Color.WHITE),
                    new Color(255, 71, 87, 175), ACCENT_RED, "Xóa khỏi hàng chờ");

            playRowBtn.addActionListener(e -> playQueuedSong(index));
            removeRowBtn.addActionListener(e -> removeQueuedSong(index));
            actionBox.add(playRowBtn);
            actionBox.add(removeRowBtn);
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
            removeRowBtn.addMouseListener(hoverHandler);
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
     * Khung hiển thị LỜI BÀI HÁT mẫu tĩnh theo phong cách Dark Neon Studio.
     */
    static class LyricsPanel extends JPanel {
        private static final String MAIN_LYRIC = "Đêm nay ánh đèn sân khấu bừng sáng cùng giai điệu";
        private static final String NEXT_LYRIC = "Hòa giọng say mê qua từng nhịp nhạc vang xa...";

        LyricsPanel() {
            setOpaque(false);
            setLayout(new BorderLayout());
            setBorder(new EmptyBorder(12, 18, 14, 18));

            JPanel header = new JPanel(new BorderLayout());
            header.setOpaque(false);
            JLabel lbl = new JLabel("LỜI BÀI HÁT");
            lbl.setFont(new Font("Segoe UI", Font.BOLD, 11));
            lbl.setForeground(ACCENT_PINK);
            header.add(lbl, BorderLayout.WEST);

            JPanel dots = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 2));
            dots.setOpaque(false);
            dots.add(new StatusDot(ACCENT_PINK, 6));
            dots.add(new StatusDot(ACCENT_PURPLE, 6));
            dots.add(new StatusDot(ACCENT_CYAN, 6));
            header.add(dots, BorderLayout.EAST);
            add(header, BorderLayout.NORTH);

            JPanel center = new JPanel() {
                @Override
                protected void paintComponent(Graphics g) {
                    super.paintComponent(g);
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

                    int w = getWidth();
                    int h = getHeight();
                    int mainY = (int) (h * 0.44);

                    // Dòng lời chính to, sáng màu trắng ở giữa kèm hiệu ứng ánh sáng nhẹ
                    int fontSize = 21;
                    Font mainFont = new Font("Segoe UI", Font.BOLD, fontSize);
                    FontMetrics fmMain = g2.getFontMetrics(mainFont);
                    while (fontSize > 15 && fmMain.stringWidth(MAIN_LYRIC) > w - 28) {
                        fontSize--;
                        mainFont = new Font("Segoe UI", Font.BOLD, fontSize);
                        fmMain = g2.getFontMetrics(mainFont);
                    }
                    g2.setFont(mainFont);
                    int mainW = fmMain.stringWidth(MAIN_LYRIC);
                    int mainX = Math.max(12, (w - mainW) / 2);

                    g2.setColor(new Color(0, 229, 255, 55));
                    g2.drawString(MAIN_LYRIC, mainX, mainY + 2);
                    g2.setColor(Color.WHITE);
                    g2.drawString(MAIN_LYRIC, mainX, mainY);

                    // Dòng tiếp theo nhỏ hơn, mờ hơn ở dưới
                    Font nextFont = new Font("Segoe UI", Font.PLAIN, 14);
                    g2.setFont(nextFont);
                    FontMetrics fmNext = g2.getFontMetrics();
                    int nextW = fmNext.stringWidth(NEXT_LYRIC);
                    int nextX = Math.max(12, (w - nextW) / 2);
                    int nextY = mainY + 34;
                    g2.setColor(TEXT_MUTED);
                    g2.drawString(NEXT_LYRIC, nextX, nextY);

                    // Thanh tiến độ trang trí với gradient hồng -> xanh cyan
                    int barW = Math.min(340, Math.max(180, w - 120));
                    int barH = 5;
                    int barX = (w - barW) / 2;
                    int barY = Math.min(h - 26, nextY + 24);
                    g2.setColor(new Color(42, 48, 74));
                    g2.fillRoundRect(barX, barY, barW, barH, barH, barH);

                    int activeW = (int) (barW * 0.46);
                    GradientPaint barGrad = new GradientPaint(barX, barY, ACCENT_PINK, barX + activeW, barY, ACCENT_CYAN);
                    g2.setPaint(barGrad);
                    g2.fillRoundRect(barX, barY, activeW, barH, barH, barH);

                    // Chấm sáng tại vị trí thanh tiến độ
                    g2.setColor(new Color(0, 229, 255, 90));
                    g2.fillOval(barX + activeW - 6, barY - 4, 13, 13);
                    g2.setColor(Color.WHITE);
                    g2.fillOval(barX + activeW - 3, barY - 1, 7, 7);

                    // Hàng chấm trang trí phía dưới thanh tiến độ
                    int dotCount = 5;
                    int dotGap = 14;
                    int totalDotsW = (dotCount - 1) * dotGap;
                    int dotStartX = (w - totalDotsW) / 2;
                    int dotY = barY + 14;
                    for (int i = 0; i < dotCount; i++) {
                        boolean active = i <= 2;
                        g2.setColor(active ? (i == 2 ? ACCENT_CYAN : ACCENT_PINK) : new Color(64, 72, 102));
                        int r = (i == 2) ? 6 : 4;
                        g2.fillOval(dotStartX + i * dotGap - r / 2, dotY - r / 2, r, r);
                    }

                    g2.dispose();
                }
            };
            center.setOpaque(false);
            add(center, BorderLayout.CENTER);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();
            GradientPaint bg = new GradientPaint(0, 0, new Color(15, 18, 32), w, h, new Color(25, 16, 40));
            g2.setPaint(bg);
            g2.fill(new RoundRectangle2D.Float(0, 0, w, h, 18, 18));
            g2.setColor(new Color(255, 46, 147, 50));
            g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, w - 1f, h - 1f, 18, 18));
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
            g2.fill(new RoundRectangle2D.Float(0, 0, w, h, 12, 12));

            int gap = 4;
            int barW = Math.max(4, (w - 24 - (bars.length - 1) * gap) / bars.length);
            int totalW = bars.length * barW + (bars.length - 1) * gap;
            int startX = (w - totalW) / 2;
            for (int i = 0; i < bars.length; i++) {
                int barH = Math.max(6, (int) (bars[i] * (h - 24)));
                int x = startX + i * (barW + gap);
                int y = (h - barH) / 2;
                GradientPaint gp = new GradientPaint(x, y, ACCENT_PINK, x, y + barH, ACCENT_CYAN);
                g2.setPaint(gp);
                g2.fill(new RoundRectangle2D.Float(x, y, barW, barH, 6, 6));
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
