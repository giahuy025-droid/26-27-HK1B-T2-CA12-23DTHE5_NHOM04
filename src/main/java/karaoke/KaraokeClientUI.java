package karaoke;

import javax.sound.sampled.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicSliderUI;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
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

/**
 * Giao diện đồ họa Java Swing hiện đại (Dark Neon Karaoke) cho Karaoke Client.
 */
public class KaraokeClientUI extends JFrame {

    // Bảng màu Dark Neon Karaoke
    private static final Color BG_DARK = new Color(13, 15, 23);
    private static final Color BG_CARD = new Color(22, 26, 40);
    private static final Color BG_CARD_ALT = new Color(30, 35, 54);
    private static final Color ACCENT_PINK = new Color(255, 46, 147);
    private static final Color ACCENT_CYAN = new Color(0, 229, 255);
    private static final Color ACCENT_GREEN = new Color(46, 213, 115);
    private static final Color ACCENT_RED = new Color(255, 71, 87);
    private static final Color TEXT_PRIMARY = new Color(242, 244, 255);
    private static final Color TEXT_MUTED = new Color(148, 158, 184);

    private final JTextField hostField = createStyledField("127.0.0.1", 10);
    private final JTextField nameField = createStyledField("Singer", 8);
    private final JTextField roomField = createStyledField("default", 8);
    private final JPasswordField passField = createStyledPasswordField(6);
    private final NeonButton roomsBtn = new NeonButton("Rooms", BG_CARD_ALT);
    private final NeonButton createRoomBtn = new NeonButton("Create", ACCENT_CYAN);
    private final NeonButton connectBtn = new NeonButton("CONNECT", ACCENT_PINK);
    private final JLabel statusDot = new JLabel("●");
    private final JLabel statusLabel = new JLabel("Offline");

    private final DefaultListModel<String> usersModel = new DefaultListModel<>();
    private final JList<String> usersList = new JList<>(usersModel);

    private final DefaultListModel<String> songsModel = new DefaultListModel<>();
    private final JList<String> songsList = new JList<>(songsModel);
    private final List<Integer> songIds = new ArrayList<>();

    private final JLabel nowPlayingTitle = new JLabel("READY TO SING", SwingConstants.CENTER);
    private final JLabel nowPlayingSub = new JLabel("Select a song from the library to start", SwingConstants.CENTER);
    private final JLabel netStatsLabel = new JLabel("Loss: 0.0%  |  Jitter: 0 ms  |  Buffer: 0", SwingConstants.CENTER);
    private final VisualizerPanel visualizer = new VisualizerPanel();
    private final JTextArea logArea = new JTextArea();

    private final NeonButton refreshSongsBtn = new NeonButton("Refresh", BG_CARD_ALT);
    private final NeonButton pickBtn = new NeonButton("▶ Sing This", ACCENT_CYAN);
    private final NeonButton pauseBtn = new NeonButton("⏸ Pause", BG_CARD_ALT);
    private final NeonButton resumeBtn = new NeonButton("▶ Resume", BG_CARD_ALT);
    private final NeonButton stopBtn = new NeonButton("⏹ Stop", ACCENT_RED);
    private final NeonButton recordBtn = new NeonButton("⏺ Record", BG_CARD_ALT);
    private final NeonButton micBtn = new NeonButton("🎙 Mic: ON", ACCENT_GREEN);
    private final JSlider musicSlider = new JSlider(0, 100, 80);
    private final JLabel musicValueLabel = new JLabel("80%");
    private final JSlider vocalSlider = new JSlider(0, 100, 80);
    private final JLabel vocalValueLabel = new JLabel("80%");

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

    public KaraokeClientUI() {
        super("KARAOKE LIVE • NHÓM 04");
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setSize(1040, 660);
        setMinimumSize(new Dimension(860, 560));
        setLocationRelativeTo(null);

        initLayout();
        initListeners();
        setControlsEnabled(false);
    }

    private void initLayout() {
        JPanel root = new JPanel(new BorderLayout(14, 14)) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                GradientPaint gp = new GradientPaint(0, 0, BG_DARK, getWidth(), getHeight(), new Color(20, 14, 34));
                g2.setPaint(gp);
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.dispose();
            }
        };
        root.setBorder(new EmptyBorder(14, 16, 14, 16));
        setContentPane(root);

        // TOP BAR
        RoundedPanel topBar = new RoundedPanel(18, BG_CARD);
        topBar.setLayout(new BorderLayout(12, 0));
        topBar.setBorder(new EmptyBorder(10, 16, 10, 16));

        JLabel brand = new JLabel("🎤 KARAOKE LIVE");
        brand.setFont(new Font("Segoe UI", Font.BOLD, 18));
        brand.setForeground(ACCENT_PINK);
        topBar.add(brand, BorderLayout.WEST);

        JPanel connRow1 = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        connRow1.setOpaque(false);
        connRow1.add(createMutedLabel("Server"));
        connRow1.add(hostField);
        connRow1.add(createMutedLabel("Name"));
        connRow1.add(nameField);
        statusDot.setForeground(ACCENT_RED);
        statusDot.setFont(new Font("Segoe UI", Font.PLAIN, 14));
        statusLabel.setForeground(TEXT_MUTED);
        statusLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
        connRow1.add(statusDot);
        connRow1.add(statusLabel);

        JPanel connRow2 = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        connRow2.setOpaque(false);
        connRow2.add(createMutedLabel("Room"));
        connRow2.add(roomField);
        connRow2.add(createMutedLabel("Pass"));
        connRow2.add(passField);
        connRow2.add(roomsBtn);
        connRow2.add(createRoomBtn);
        connRow2.add(connectBtn);

        JPanel connForm = new JPanel(new GridLayout(2, 1, 0, 6));
        connForm.setOpaque(false);
        connForm.add(connRow1);
        connForm.add(connRow2);
        topBar.add(connForm, BorderLayout.EAST);
        root.add(topBar, BorderLayout.NORTH);

        // LEFT SIDEBAR: Users + Songs
        JPanel leftPanel = new JPanel(new GridLayout(2, 1, 0, 12));
        leftPanel.setOpaque(false);
        leftPanel.setPreferredSize(new Dimension(290, 0));

        // Users Card
        RoundedPanel usersCard = new RoundedPanel(18, BG_CARD);
        usersCard.setLayout(new BorderLayout(0, 8));
        usersCard.setBorder(new EmptyBorder(12, 14, 12, 14));
        JLabel usersTitle = new JLabel("SINGERS IN ROOM");
        usersTitle.setFont(new Font("Segoe UI", Font.BOLD, 12));
        usersTitle.setForeground(ACCENT_CYAN);
        usersCard.add(usersTitle, BorderLayout.NORTH);
        styleList(usersList);
        usersCard.add(wrapScroll(usersList), BorderLayout.CENTER);
        leftPanel.add(usersCard);

        // Songs Card
        RoundedPanel songsCard = new RoundedPanel(18, BG_CARD);
        songsCard.setLayout(new BorderLayout(0, 8));
        songsCard.setBorder(new EmptyBorder(12, 14, 12, 14));
        JLabel songsTitle = new JLabel("SONG LIBRARY");
        songsTitle.setFont(new Font("Segoe UI", Font.BOLD, 12));
        songsTitle.setForeground(ACCENT_PINK);
        songsCard.add(songsTitle, BorderLayout.NORTH);
        styleList(songsList);
        songsCard.add(wrapScroll(songsList), BorderLayout.CENTER);
        JPanel songBtns = new JPanel(new GridLayout(1, 2, 8, 0));
        songBtns.setOpaque(false);
        songBtns.add(refreshSongsBtn);
        songBtns.add(pickBtn);
        songsCard.add(songBtns, BorderLayout.SOUTH);
        leftPanel.add(songsCard);

        root.add(leftPanel, BorderLayout.WEST);

        // CENTER STAGE: Now Playing + Visualizer + Lyrics/Activity
        RoundedPanel stageCard = new RoundedPanel(22, BG_CARD);
        stageCard.setLayout(new BorderLayout(0, 12));
        stageCard.setBorder(new EmptyBorder(18, 20, 16, 20));

        JPanel nowPlayingBox = new JPanel(new GridLayout(3, 1, 0, 4));
        nowPlayingBox.setOpaque(false);
        nowPlayingTitle.setFont(new Font("Segoe UI", Font.BOLD, 24));
        nowPlayingTitle.setForeground(TEXT_PRIMARY);
        nowPlayingSub.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        nowPlayingSub.setForeground(TEXT_MUTED);
        netStatsLabel.setFont(new Font("Consolas", Font.PLAIN, 12));
        netStatsLabel.setForeground(ACCENT_CYAN);
        nowPlayingBox.add(nowPlayingTitle);
        nowPlayingBox.add(nowPlayingSub);
        nowPlayingBox.add(netStatsLabel);
        stageCard.add(nowPlayingBox, BorderLayout.NORTH);

        JPanel centerContent = new JPanel(new BorderLayout(0, 12));
        centerContent.setOpaque(false);
        visualizer.setPreferredSize(new Dimension(0, 140));
        centerContent.add(visualizer, BorderLayout.NORTH);

        logArea.setEditable(false);
        logArea.setFont(new Font("Consolas", Font.PLAIN, 13));
        logArea.setBackground(new Color(16, 19, 30));
        logArea.setForeground(new Color(210, 220, 245));
        logArea.setBorder(new EmptyBorder(10, 12, 10, 12));
        JScrollPane logScroll = wrapScroll(logArea);
        logScroll.setBorder(BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(BG_CARD_ALT),
                "LIVE STAGE & LYRICS",
                0, 0, new Font("Segoe UI", Font.BOLD, 11), TEXT_MUTED));
        centerContent.add(logScroll, BorderLayout.CENTER);

        stageCard.add(centerContent, BorderLayout.CENTER);
        root.add(stageCard, BorderLayout.CENTER);

        // BOTTOM PLAYER BAR
        RoundedPanel bottomBar = new RoundedPanel(18, BG_CARD);
        bottomBar.setLayout(new BorderLayout(12, 0));
        bottomBar.setBorder(new EmptyBorder(10, 18, 10, 18));

        JPanel playbackControls = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        playbackControls.setOpaque(false);
        playbackControls.add(pauseBtn);
        playbackControls.add(resumeBtn);
        playbackControls.add(stopBtn);
        playbackControls.add(recordBtn);
        bottomBar.add(playbackControls, BorderLayout.WEST);

        JPanel audioControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 0));
        audioControls.setOpaque(false);
        audioControls.add(micBtn);
        audioControls.add(createMutedLabel("🎵 Music"));
        styleSlider(musicSlider);
        musicSlider.setPreferredSize(new Dimension(110, 26));
        musicValueLabel.setForeground(ACCENT_PINK);
        musicValueLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
        audioControls.add(musicSlider);
        audioControls.add(musicValueLabel);

        audioControls.add(createMutedLabel("🎙 Vocal"));
        styleSlider(vocalSlider);
        vocalSlider.setPreferredSize(new Dimension(110, 26));
        vocalValueLabel.setForeground(ACCENT_CYAN);
        vocalValueLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
        audioControls.add(vocalSlider);
        audioControls.add(vocalValueLabel);
        bottomBar.add(audioControls, BorderLayout.EAST);

        root.add(bottomBar, BorderLayout.SOUTH);
    }

    private void initListeners() {
        roomsBtn.addActionListener(e -> fetchRooms());
        createRoomBtn.addActionListener(e -> connect(true));
        connectBtn.addActionListener(e -> {
            if (connected.get())
                disconnect();
            else
                connect(false);
        });

        refreshSongsBtn.addActionListener(e -> sendCommand("SONGS"));
        pickBtn.addActionListener(e -> pickSelectedSong());
        songsList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && connected.get())
                    pickSelectedSong();
            }
        });

        pauseBtn.addActionListener(e -> sendCommand("PAUSE"));
        resumeBtn.addActionListener(e -> sendCommand("RESUME"));
        stopBtn.addActionListener(e -> sendCommand("STOP"));
        recordBtn.addActionListener(e -> toggleRecord());

        micBtn.addActionListener(e -> {
            if (mic == null) {
                appendLog("No microphone available.");
                return;
            }
            boolean on = !micOn.get();
            micOn.set(on);
            micBtn.setText(on ? "🎙 Mic: ON" : "🔇 Mic: OFF");
            micBtn.setAccentColor(on ? ACCENT_GREEN : BG_CARD_ALT);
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

    private void fetchRooms() {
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
                        showRoomListDialog(resp.substring(9).trim());
                    } else {
                        appendLog("Rooms response: " + resp);
                    }
                });
            } catch (IOException ex) {
                SwingUtilities.invokeLater(() -> appendLog("Cannot fetch rooms: " + ex.getMessage()));
            }
        }, "ui-rooms-fetch").start();
    }

    private void showRoomListDialog(String raw) {
        if (raw.isEmpty()) {
            JOptionPane.showMessageDialog(this, "No active rooms.", "Rooms", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        List<String> labels = new ArrayList<>();
        List<String> names = new ArrayList<>();
        for (String item : raw.split(";")) {
            String[] p = item.split("\\|");
            if (p.length >= 3) {
                names.add(p[0]);
                labels.add(p[0] + "  (" + p[1] + " users)" + ("1".equals(p[2]) ? "  [LOCKED]" : ""));
            }
        }
        if (labels.isEmpty()) return;
        Object choice = JOptionPane.showInputDialog(this, "Select a room:", "Rooms",
                JOptionPane.PLAIN_MESSAGE, null, labels.toArray(), labels.get(0));
        if (choice != null) {
            int idx = labels.indexOf(choice);
            if (idx >= 0 && !connected.get()) {
                roomField.setText(names.get(idx));
            }
        }
    }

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
        statusDot.setForeground(Color.ORANGE);
        statusLabel.setText(createFirst ? "Creating room..." : "Connecting...");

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
                    statusDot.setForeground(ACCENT_GREEN);
                    statusLabel.setText(currentRoom + " • ID " + clientId);
                    statusLabel.setForeground(ACCENT_GREEN);
                    connectBtn.setText("DISCONNECT");
                    connectBtn.setAccentColor(ACCENT_RED);
                    connectBtn.setEnabled(true);
                    hostField.setEnabled(false);
                    nameField.setEnabled(false);
                    roomField.setEnabled(false);
                    passField.setEnabled(false);
                    createRoomBtn.setEnabled(false);
                    setControlsEnabled(true);
                    if (mic == null) {
                        micBtn.setText("No Mic");
                        micBtn.setEnabled(false);
                    } else {
                        micOn.set(true);
                        micBtn.setText("🎙 Mic: ON");
                        micBtn.setAccentColor(ACCENT_GREEN);
                    }
                    appendLog("✓ Joined room '" + currentRoom + "' as " + finalName + " (ID=" + clientId + ")");
                });

                startAudioThreads();
                sendCommand("SONGS");
                readTcpLoop(in);
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    JOptionPane.showMessageDialog(this,
                            "Connection failed: " + ex.getMessage(),
                            "Error", JOptionPane.ERROR_MESSAGE);
                    connectBtn.setEnabled(true);
                    createRoomBtn.setEnabled(true);
                    statusDot.setForeground(ACCENT_RED);
                    statusLabel.setText("Offline");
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
                    appendLog("Disconnected from server.");
                    disconnect();
                });
            }
        }
    }

    private void handleServerMessage(String line) {
        if (line.startsWith("ROOMLIST ")) {
            showRoomListDialog(line.substring(9).trim());
        } else if (line.startsWith("SONGLIST ")) {
            songsModel.clear();
            songIds.clear();
            String raw = line.substring(9).trim();
            if (!raw.isEmpty()) {
                for (String item : raw.split(";")) {
                    String[] parts = item.split("\\|", 2);
                    if (parts.length == 2) {
                        try {
                            songIds.add(Integer.parseInt(parts[0]));
                            songsModel.addElement("♪  " + parts[1]);
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
            }
        } else if (line.startsWith("USERS ")) {
            usersModel.clear();
            String raw = line.substring(6).trim();
            if (!raw.isEmpty()) {
                for (String u : raw.split(",")) {
                    usersModel.addElement("👤  " + u);
                }
            }
        } else if (line.startsWith("LOAD ")) {
            String[] p = line.substring(5).split("\\s+", 3);
            int songIdx = Integer.parseInt(p[0]);
            int size = Integer.parseInt(p[1]);
            String title = p.length > 2 ? p[2] : "";
            localPlaying.set(false);
            nowPlayingTitle.setText("⏳ " + title);
            nowPlayingSub.setText("Preloading backing track...");
            appendLog("⏳ Preloading: " + title);
            new Thread(() -> {
                try {
                    localMusicPcm = AudioConfig.downloadSongPcm(currentHost, currentRoom, songIdx, size);
                    localSongIdx = songIdx;
                    sendCommand("READY " + songIdx);
                } catch (IOException ex) {
                    SwingUtilities.invokeLater(() -> appendLog("Failed to preload song: " + ex.getMessage()));
                }
            }, "ui-song-preload").start();
        } else if (line.startsWith("START ")) {
            String[] p = line.substring(6).split("\\s+");
            int songIdx = Integer.parseInt(p[0]);
            int offsetMs = p.length > 1 ? Integer.parseInt(p[1]) : 0;
            if (localSongIdx == songIdx && localMusicPcm != null) {
                localPosBytes = offsetMs * AudioConfig.BYTES_PER_MS;
                localPlaying.set(true);
            }
        } else if (line.startsWith("NOW ")) {
            String song = line.substring(4);
            if (song.equals("(none)")) localPlaying.set(false);
            nowPlayingTitle.setText(song.equals("(none)") ? "READY TO SING" : "♪ " + song);
            nowPlayingSub.setText(song.equals("(none)") ? "Select a song from the library" : "Now Playing • Live Mix");
            appendLog("▶ Now playing: " + song);
        } else if (line.startsWith("PAUSED ")) {
            localPlaying.set(false);
            String song = line.substring(7);
            nowPlayingTitle.setText("⏸ " + song);
            nowPlayingSub.setText("Paused");
            appendLog("⏸ Paused: " + song);
        } else if (line.startsWith("RESUMED ")) {
            String song = line.substring(8);
            nowPlayingTitle.setText("♪ " + song);
            nowPlayingSub.setText("Now Playing • Live Mix");
            appendLog("▶ Resumed: " + song);
        } else {
            appendLog(line);
        }
    }

    private void pickSelectedSong() {
        int idx = songsList.getSelectedIndex();
        if (idx < 0 || idx >= songIds.size()) {
            appendLog("Please select a song from the library.");
            return;
        }
        sendCommand("PICK " + songIds.get(idx));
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
                recordBtn.setText("⏹ Recording");
                recordBtn.setAccentColor(ACCENT_RED);
                appendLog("⏺ Recording mix -> " + outPath.toAbsolutePath());
            } catch (IOException ex) {
                appendLog("Cannot start recording: " + ex.getMessage());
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
                appendLog("✓ Saved recording: " + rec.getOutputPath().toAbsolutePath());
            } catch (IOException ex) {
                appendLog("Failed to save recording: " + ex.getMessage());
            }
        }
        SwingUtilities.invokeLater(() -> {
            recordBtn.setText("⏺ Record");
            recordBtn.setAccentColor(BG_CARD_ALT);
        });
    }

    private void disconnect() {
        stopRecording();
        localPlaying.set(false);
        localMusicPcm = null;
        localSongIdx = -1;
        if (connected.compareAndSet(true, false)) {
            if (out != null)
                out.println("LEAVE");
        }
        closeResources();
        SwingUtilities.invokeLater(() -> {
            statusDot.setForeground(ACCENT_RED);
            statusLabel.setText("Offline");
            statusLabel.setForeground(TEXT_MUTED);
            connectBtn.setText("CONNECT");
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
            nowPlayingTitle.setText("READY TO SING");
            nowPlayingSub.setText("Select a song from the library to start");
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
        refreshSongsBtn.setEnabled(enabled);
        pickBtn.setEnabled(enabled);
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

    // --- UI Helpers ---
    private static JTextField createStyledField(String text, int cols) {
        JTextField f = new JTextField(text, cols);
        f.setBackground(BG_CARD_ALT);
        f.setForeground(TEXT_PRIMARY);
        f.setCaretColor(ACCENT_CYAN);
        f.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        f.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(55, 62, 92)),
                new EmptyBorder(5, 8, 5, 8)));
        return f;
    }

    private static JPasswordField createStyledPasswordField(int cols) {
        JPasswordField f = new JPasswordField(cols);
        f.setBackground(BG_CARD_ALT);
        f.setForeground(TEXT_PRIMARY);
        f.setCaretColor(ACCENT_CYAN);
        f.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        f.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(55, 62, 92)),
                new EmptyBorder(5, 8, 5, 8)));
        return f;
    }

    private static JLabel createMutedLabel(String text) {
        JLabel l = new JLabel(text);
        l.setForeground(TEXT_MUTED);
        l.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        return l;
    }

    private static void styleList(JList<String> list) {
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setBackground(new Color(16, 19, 30));
        list.setForeground(TEXT_PRIMARY);
        list.setSelectionBackground(new Color(255, 46, 147, 90));
        list.setSelectionForeground(Color.WHITE);
        list.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        list.setFixedCellHeight(30);
    }

    private static JScrollPane wrapScroll(Component c) {
        JScrollPane sp = new JScrollPane(c);
        sp.setBorder(BorderFactory.createLineBorder(new Color(38, 44, 68)));
        sp.getViewport().setBackground(new Color(16, 19, 30));
        return sp;
    }

    private static void styleSlider(JSlider slider) {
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
                g2.setColor(ACCENT_CYAN);
                g2.fillRoundRect(trackRect.x, cy - 3, Math.max(0, fillW), 6, 6, 6);
                g2.dispose();
            }

            @Override
            public void paintThumb(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(Color.WHITE);
                g2.fillOval(thumbRect.x + 2, thumbRect.y + 4, 12, 12);
                g2.dispose();
            }
        });
    }

    static class RoundedPanel extends JPanel {
        private final int radius;
        private final Color bg;

        RoundedPanel(int radius, Color bg) {
            this.radius = radius;
            this.bg = bg;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(bg);
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), radius, radius));
            g2.setColor(new Color(255, 255, 255, 18));
            g2.draw(new RoundRectangle2D.Float(0, 0, getWidth() - 1f, getHeight() - 1f, radius, radius));
            g2.dispose();
            super.paintComponent(g);
        }
    }

    static class NeonButton extends JButton {
        private Color accent;
        private boolean hovered = false;

        NeonButton(String text, Color accent) {
            super(text);
            this.accent = accent;
            setFont(new Font("Segoe UI", Font.BOLD, 12));
            setForeground(Color.WHITE);
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(new EmptyBorder(8, 16, 8, 16));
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
            Color base = isEnabled() ? (hovered ? accent.brighter() : accent) : new Color(45, 50, 70);
            g2.setColor(base);
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 14, 14));
            g2.dispose();
            super.paintComponent(g);
        }
    }

    static class VisualizerPanel extends JPanel {
        private final float[] bars = new float[32];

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
            for (int i = 0; i < bars.length; i++)
                bars[i] = 0f;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();
            g2.setColor(new Color(16, 19, 30));
            g2.fill(new RoundRectangle2D.Float(0, 0, w, h, 16, 16));

            int barW = Math.max(6, (w - 40) / bars.length - 4);
            int startX = (w - (bars.length * (barW + 4))) / 2;
            for (int i = 0; i < bars.length; i++) {
                int barH = Math.max(6, (int) (bars[i] * (h - 28)));
                int x = startX + i * (barW + 4);
                int y = (h - barH) / 2;
                GradientPaint gp = new GradientPaint(x, y, ACCENT_PINK, x, y + barH, ACCENT_CYAN);
                g2.setPaint(gp);
                g2.fill(new RoundRectangle2D.Float(x, y, barW, barH, 6, 6));
            }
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
