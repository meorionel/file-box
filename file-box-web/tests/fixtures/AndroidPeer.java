import java.io.*;
import java.net.*;
import java.util.*;

/** JVM reference endpoint using the same DataInput/OutputStream operations as WireProtocol.kt. */
class AndroidPeer {
    record Entry(String id, String name, long size, String mime) {}
    static volatile boolean visible = true;
    static final byte[] CONTENT = new byte[] {0, 1, 127, (byte)128, (byte)255};
    static final List<Entry> FILES = List.of(
        new Entry("android-file", "手机 文件😀.bin", CONTENT.length, "application/octet-stream"),
        new Entry("android-empty", "空文件.txt", 0, "text/plain")
    );

    static void request(DataOutputStream out, String command) throws Exception {
        out.writeUTF("FILEBOX/1"); out.writeUTF(command); out.flush();
    }
    static void catalog(DataOutputStream out, List<Entry> files) throws Exception {
        out.writeInt(files.size());
        for (Entry file : files) {
            out.writeUTF(file.id()); out.writeUTF(file.name()); out.writeLong(file.size()); out.writeUTF(file.mime());
        }
        out.flush();
    }
    static List<Entry> readCatalog(DataInputStream in) throws Exception {
        int count = in.readInt();
        if (count < 0 || count > 10000) throw new IOException("bad catalog");
        List<Entry> files = new ArrayList<>();
        for (int i = 0; i < count; i++) files.add(new Entry(in.readUTF(), in.readUTF(), in.readLong(), in.readUTF()));
        return files;
    }
    static void emitCatalog(List<Entry> files) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        catalog(new DataOutputStream(bytes), files);
        System.out.println("CATALOG\t" + Base64.getEncoder().encodeToString(bytes.toByteArray()));
        System.out.flush();
    }
    static void serve(Socket socket) {
        try (socket; var in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
             var out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()))) {
            if (!in.readUTF().equals("FILEBOX/1")) return;
            switch (in.readUTF()) {
                case "WATCH":
                    while (!socket.isClosed()) { catalog(out, visible ? FILES : List.of()); Thread.sleep(100); }
                    break;
                case "GET":
                    String id = in.readUTF();
                    if (!visible || FILES.stream().noneMatch(file -> file.id().equals(id))) { out.writeLong(-1); out.flush(); return; }
                    byte[] content = id.equals("android-empty") ? new byte[0] : CONTENT;
                    out.writeLong(content.length); out.write(content); out.flush();
                    break;
            }
        } catch (Exception ignored) {}
    }
    public static void main(String[] args) throws Exception {
        if (args[0].equals("server")) {
            try (ServerSocket server = new ServerSocket(0, 10)) {
                Thread accept = new Thread(() -> {
                    try { while (!server.isClosed()) {
                        Socket socket = server.accept();
                        Thread worker = new Thread(() -> serve(socket)); worker.setDaemon(true); worker.start();
                    } } catch (IOException ignored) {}
                });
                accept.setDaemon(true); accept.start();
                System.out.println("PORT\t" + server.getLocalPort()); System.out.flush();
                BufferedReader input = new BufferedReader(new InputStreamReader(System.in));
                String line;
                while ((line = input.readLine()) != null) {
                    if (line.equals("hide")) visible = false;
                    if (line.equals("show")) visible = true;
                    if (line.equals("quit")) break;
                }
            }
        } else if (args[0].equals("watch")) {
            int port = Integer.parseInt(args[1]);
            try (Socket socket = new Socket("127.0.0.1", port);
                 var in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
                 var out = new DataOutputStream(socket.getOutputStream())) {
                request(out, "WATCH");
                String downloaded = "";
                while (true) {
                    List<Entry> files = readCatalog(in); emitCatalog(files);
                    if (!files.isEmpty() && !downloaded.equals(files.get(0).id())) {
                        Entry file = files.get(0);
                        try (Socket download = new Socket("127.0.0.1", port);
                             var get = new DataOutputStream(download.getOutputStream());
                             var data = new DataInputStream(download.getInputStream())) {
                            request(get, "GET"); get.writeUTF(file.id()); get.flush();
                            long length = data.readLong();
                            if (length != file.size() || length > 100000000) throw new IOException("wrong file length");
                            byte[] bytes = data.readNBytes((int)length);
                            if (bytes.length != length) throw new EOFException();
                            System.out.println("FILE\t" + Base64.getEncoder().encodeToString(bytes)); System.out.flush();
                        }
                        downloaded = file.id();
                    }
                }
            }
        } else if (args[0].equals("utf")) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            new DataOutputStream(bytes).writeUTF("中文\u0000😀");
            System.out.println(Base64.getEncoder().encodeToString(bytes.toByteArray()));
        }
    }
}
