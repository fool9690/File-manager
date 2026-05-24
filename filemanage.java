package OOPSProject;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.sql.*;
import java.util.Vector;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class filemanage {
    public static void main(String[] args) {
        DB.connect();
        new AuthUI();
    }
}

class DB {
    static Connection con;

    static void connect() {
        try {
            con = DriverManager.getConnection("jdbc:postgresql://localhost:5432/filemanager", "postgres", "root");
        } catch (Exception e) {
            System.out.println(e);
        }
    }
}

class AuthUI {

    JFrame f = new JFrame("auth");

    AuthUI() {
        f.setSize(300,200);
        f.setLayout(new GridLayout(4,1));

        JTextField u = new JTextField();
        JPasswordField p = new JPasswordField();

        JButton l = new JButton("login");
        JButton r = new JButton("register");

        f.add(u);
        f.add(p);
        f.add(l);
        f.add(r);

        l.addActionListener(e -> login(u.getText(), new String(p.getPassword())));
        r.addActionListener(e -> register(u.getText(), new String(p.getPassword())));

        f.setVisible(true);
    }

    String h(String p) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] result = md.digest(p.getBytes());

            String hash = "";

            for (int i = 0; i < result.length; i++) {
                int val = result[i] & 0xff;

                if (val < 16) {
                    hash = hash + "0";
                }

                hash = hash + Integer.toHexString(val);
            }

            return hash;

        } catch (Exception e) {
            e.printStackTrace();
            return "";
        }
    }

    void login(String u, String p) {
        try {
            PreparedStatement ps = DB.con.prepareStatement("select * from users where username=? and passwordhash=?");
            ps.setString(1, u);
            ps.setString(2, h(p));

            ResultSet rs = ps.executeQuery();

            if (rs.next()) {
                int uid = rs.getInt("id");
                f.dispose();
                new DashUI(uid);
            } else {
                JOptionPane.showMessageDialog(f,"invalid");
            }

        } catch (Exception e) {
            System.out.println(e);
        }
    }

    void register(String u, String p) {
        try {
            PreparedStatement ps = DB.con.prepareStatement("insert into users(username,passwordhash) values(?,?)");
            ps.setString(1, u);
            ps.setString(2, h(p));
            ps.executeUpdate();

            JOptionPane.showMessageDialog(f,"registered");

        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}

class DashUI {

    int uid;
    DefaultTableModel m = new DefaultTableModel();

    DashUI(int uid) {
        this.uid = uid;

        JFrame f = new JFrame("dashboard");
        f.setSize(700,500);

        JTable t = new JTable(m);

        m.addColumn("id");
        m.addColumn("name");
        m.addColumn("size");

        load();

        JButton up = new JButton("upload");
        JButton down = new JButton("download");

        up.addActionListener(e -> FileService.upload(uid, this));

        down.addActionListener(e -> {
            int r = t.getSelectedRow();
            if (r != -1) {
                int id = (int)m.getValueAt(r,0);
                FileService.download(uid, id);
            }
        });

        JPanel main = new JPanel(new BorderLayout());

        main.add(new JScrollPane(t), BorderLayout.CENTER);

        JPanel controls = new JPanel();
        controls.add(up);
        controls.add(down);

        main.add(controls, BorderLayout.NORTH);

        JScrollPane dlScroll = new JScrollPane(FileService.getPanel());
        dlScroll.setPreferredSize(new Dimension(700,180));

        main.add(dlScroll, BorderLayout.SOUTH);

        f.add(main);
        f.setVisible(true);
    }

    void load() {
        try {
            m.setRowCount(0);

            PreparedStatement ps = DB.con.prepareStatement("select * from files where userid=?");
            ps.setInt(1, uid);

            ResultSet rs = ps.executeQuery();

            while (rs.next()) {
                Vector<Object> v = new Vector<>();
                v.add(rs.getInt("id"));
                v.add(rs.getString("filename"));
                v.add(rs.getLong("size"));
                m.addRow(v);
            }

        } catch (Exception e) {
            System.out.println(e);
        }
    }
}

class FileService {

    static ExecutorService ex = Executors.newFixedThreadPool(3);
    static JPanel dlPanel = new JPanel();

    static {
        dlPanel.setLayout(new BoxLayout(dlPanel, BoxLayout.Y_AXIS));
    }

    static JPanel getPanel() {
        return dlPanel;
    }

    static void upload(int uid, DashUI ui) {
        JFileChooser c = new JFileChooser();

        if (c.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
            File f = c.getSelectedFile();

            try {
                String d = "uploads/" + uid;
                new File(d).mkdirs();

                Path dst = Paths.get(d + "/" + f.getName());
                Files.copy(f.toPath(), dst, StandardCopyOption.REPLACE_EXISTING);

                PreparedStatement ps = DB.con.prepareStatement("insert into files(userid,filename,path,size) values(?,?,?,?)");
                ps.setInt(1, uid);
                ps.setString(2, f.getName());
                ps.setString(3, dst.toString());
                ps.setLong(4, f.length());
                ps.executeUpdate();

                ui.load();

            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }

    static void download(int uid, int id) {

        try {
            PreparedStatement ps = DB.con.prepareStatement("select * from files where id=? and userid=?");
            ps.setInt(1, id);
            ps.setInt(2, uid);

            ResultSet rs = ps.executeQuery();

            if (!rs.next()) return;

            File src = new File(rs.getString("path"));

            JFileChooser c = new JFileChooser();
            c.setSelectedFile(new File(src.getName()));

            File dst = c.getSelectedFile();

            ex.execute(() -> runDownload(src, dst));

        } catch (Exception e) {
            System.out.println(e);
        }
    }

    static void runDownload(File src, File dst) {

        try {

            JProgressBar bar = new JProgressBar(0,100);
            JLabel lbl = new JLabel("0 kb/s");
            JButton cancel = new JButton("cancel");

            JPanel row = new JPanel(new BorderLayout());
            row.add(bar, BorderLayout.CENTER);

            JPanel right = new JPanel();
            right.add(lbl);
            right.add(cancel);

            row.add(right, BorderLayout.EAST);

            SwingUtilities.invokeLater(() -> {
                dlPanel.add(row);
                dlPanel.revalidate();
            });

            final boolean[] stop = {false};
            cancel.addActionListener(e -> stop[0] = true);

            try (InputStream in = new FileInputStream(src);
                 OutputStream out = new FileOutputStream(dst)) {

                byte[] buf = new byte[1024];
                long total = src.length();
                long read = 0;

                long lastTime = System.currentTimeMillis();
                long lastBytes = 0;

                int x;
                while ((x = in.read(buf)) != -1) {

                    if (stop[0]) {
                        out.close();
                        dst.delete();

                        SwingUtilities.invokeLater(() -> {
                            dlPanel.remove(row);
                            dlPanel.repaint();
                        });
                        return;
                    }

                    out.write(buf,0,x);
                    read += x;

                    int per = (int)((read * 100) / total);

                    long now = System.currentTimeMillis();

                    if (now - lastTime >= 500) {
                        long diff = read - lastBytes;
                        long time = now - lastTime;

                        double speed = (diff / 1024.0) / (time / 1000.0);
                        String sp = String.format("%.2f kb/s", speed);

                        SwingUtilities.invokeLater(() -> {
                            bar.setValue(per);
                            lbl.setText(sp);
                        });

                        lastTime = now;
                        lastBytes = read;
                    }

                    Thread.sleep(25);
                }

                SwingUtilities.invokeLater(() -> {
                    bar.setValue(100);
                    lbl.setText("done");
                });

            }

        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}