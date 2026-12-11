package com.stepx.swipegallery;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

/** Android Motion Photo 1.0 / legacy MicroVideo, limited to seekable single-file containers. */
final class MotionPhotoMetadata {
    private static final String CAMERA = "http://ns.google.com/photos/1.0/camera/";
    private static final String CONTAINER = "http://ns.google.com/photos/1.0/container/";
    private static final String ITEM = "http://ns.google.com/photos/1.0/container/item/";
    private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
    private static final byte[] JPEG_XMP =
            "http://ns.adobe.com/xap/1.0/\0".getBytes(StandardCharsets.US_ASCII);
    private static final int META_LIMIT = 1024 * 1024;
    private static final int XMP_LIMIT = 192 * 1024;
    private static final long VIDEO_LIMIT = 128L * 1024 * 1024;
    private static final int FTYP = tag("ftyp"), MOOV = tag("moov"), MDAT = tag("mdat"),
            MPVD = tag("mpvd"), META = tag("meta"), IINF = tag("iinf"), INFE = tag("infe"),
            ILOC = tag("iloc"), IDAT = tag("idat"), MIME = tag("mime");
    private static final Clip NONE = null;

    interface Reader { byte[] read(long offset, int count) throws IOException; }

    static final class Clip {
        final long offset, length, presentationUs;
        Clip(long offset, long length, long presentationUs) {
            this.offset = offset; this.length = length; this.presentationUs = presentationUs;
        }
    }

    private MotionPhotoMetadata() {}

    static Clip find(Reader source, long length) throws IOException {
        if (length < 48) return NONE;
        byte[] signature = source.read(0, 8);
        if ((signature[0] & 255) == 255 && (signature[1] & 255) == 216)
            return findJpeg(source, length);
        if (ByteBuffer.wrap(signature).getInt(4) == FTYP)
            return findHeif(source, length);
        return NONE;
    }

    private static Clip findJpeg(Reader source, long length) throws IOException {
        for (long pos = 2; pos + 4 <= length && pos < META_LIMIT;) {
            byte[] marker = source.read(pos, 2);
            if ((marker[0] & 255) != 255) return NONE;
            int code = marker[1] & 255;
            if (code == 255) { pos++; continue; }
            if (code == 218 || code == 217 || code == 0) return NONE;
            if (code == 1 || (code >= 208 && code <= 215)) { pos += 2; continue; }
            int size = ByteBuffer.wrap(source.read(pos + 2, 2)).getShort() & 0xffff;
            if (size < 2 || size > length - pos - 2) return NONE;
            if (code == 225 && size >= JPEG_XMP.length + 2) {
                byte[] bytes = source.read(pos + 4, size - 2);
                if (startsWith(bytes, JPEG_XMP)) {
                    Clip clip = parse(bytes, JPEG_XMP.length, length, null);
                    if (clip != null && clip.offset >= pos + size + 2 && validMovie(source, clip))
                        return clip;
                }
            }
            pos += size + 2;
        }
        return NONE;
    }

    private static Clip findHeif(Reader source, long length) throws IOException {
        Box meta = null, video = null;
        for (long next = 0, boxes = 0; next + 8 <= length && boxes++ < 256;) {
            Box box = boxAt(source, next, length);
            if (box == null) return NONE;
            if (box.type == META && box.end - box.payload <= META_LIMIT) meta = box;
            if (box.type == MPVD && !box.toEnd && box.end == length) video = box;
            next = box.end;
        }
        if (meta == null || video == null || meta.end > video.start) return NONE;
        byte[] xmp = readHeifXmp(source, meta, video.start);
        if (xmp == null) return NONE;
        Clip clip = parse(xmp, 0, length, video);
        return clip != null && validMovie(source, clip) ? clip : NONE;
    }

    private static byte[] readHeifXmp(Reader source, Box meta, long stillEnd) throws IOException {
        byte[] bytes = source.read(meta.payload, (int) (meta.end - meta.payload));
        ByteBuffer data = ByteBuffer.wrap(bytes);
        int info = 0, loc = 0, idat = -1, idatEnd = -1, infoEnd = 0, locEnd = 0;
        for (int p = 4; p + 8 <= bytes.length;) {
            int len = data.getInt(p), kind = data.getInt(p + 4);
            if (len < 8 || len > bytes.length - p) return null;
            if (kind == IINF) { info = p + 8; infoEnd = p + len; }
            if (kind == ILOC) { loc = p + 8; locEnd = p + len; }
            if (kind == IDAT) { idat = p + 8; idatEnd = p + len; }
            p += len;
        }
        if (info == 0 || loc == 0 || infoEnd - info < 6 || locEnd - loc < 8) return null;
        try {
            ByteBuffer index = ByteBuffer.wrap(bytes, info, infoEnd - info).slice();
            int v = index.getInt() >>> 24;
            long entries = v == 0 ? readUInt(index, 2) : readUInt(index, 4);
            if (entries > 4096) return null;
            Set<Long> ids = new HashSet<>();
            for (int i = 0; i < entries && index.remaining() >= 8; i++) {
                int p = index.position(), len = index.getInt(), type = index.getInt();
                if (len < 8 || len > index.limit() - p) return null;
                if (type == INFE && len >= 18) {
                    ByteBuffer item = ByteBuffer.wrap(bytes, info + p + 8, len - 8).slice();
                    int version = item.getInt() >>> 24;
                    if (version == 2 || version == 3) {
                        long id = readUInt(item, version == 2 ? 2 : 4);
                        item.getShort();
                        if (item.getInt() == MIME) {
                            readCString(item); // item name
                            String mime = readCString(item);
                            String enc = item.hasRemaining() ? readCString(item) : "";
                            if (("application/rdf+xml".equals(mime) || "application/xml".equals(mime))
                                    && enc.isEmpty()) ids.add(id);
                        }
                    }
                }
                index.position(p + len);
            }
            if (ids.isEmpty()) return null;
            ByteBuffer locations = ByteBuffer.wrap(bytes, loc, locEnd - loc).slice();
            int version = locations.getInt() >>> 24;
            if (version > 2) return null;
            int sizes = locations.get() & 255, extra = locations.get() & 255;
            int offsetSize = sizes >>> 4, lengthSize = sizes & 15, baseSize = extra >>> 4;
            int indexSize = version == 0 ? 0 : extra & 15;
            long items = readUInt(locations, version < 2 ? 2 : 4);
            if (items > 4096) return null;
            for (int i = 0; i < items; i++) {
                long id = readUInt(locations, version < 2 ? 2 : 4);
                int method = version == 0 ? 0 : locations.getShort() & 15;
                int dataRef = locations.getShort() & 0xffff;
                long base = readUInt(locations, baseSize);
                int extents = locations.getShort() & 0xffff;
                if (extents > 4096) return null;
                boolean use = ids.contains(id) && dataRef == 0 && (method == 0 || (method == 1 && idat >= 0));
                byte[] result = null;
                int used = 0;
                for (int j = 0; j < extents; j++) {
                    readUInt(locations, indexSize);
                    long off = readUInt(locations, offsetSize), len = readUInt(locations, lengthSize);
                    if (!use) continue;
                    long start = Math.addExact(base, off);
                    long bound = method == 0 ? stillEnd : idatEnd - idat;
                    if (len <= 0 || len > XMP_LIMIT - used || start < 0 || start > bound || len > bound - start) {
                        use = false;
                        continue;
                    }
                    if (result == null) result = new byte[XMP_LIMIT];
                    byte[] part = method == 0 ? source.read(start, (int) len)
                            : java.util.Arrays.copyOfRange(bytes, idat + (int) start, idat + (int) (start + len));
                    System.arraycopy(part, 0, result, used, (int) len);
                    used += (int) len;
                }
                if (use && used > 0) return java.util.Arrays.copyOf(result, used);
            }
        } catch (RuntimeException malformed) { return null; }
        return null;
    }

    private static Clip parse(byte[] packet, int offset, long length, Box mpvd) {
        int end = packet.length;
        while (end > offset && packet[end - 1] == 0) end--;
        if (end - offset <= 0 || end - offset > XMP_LIMIT) return NONE;
        // Reject DTDs even on Android implementations not exposing every JAXP hardening feature.
        if (new String(packet, offset, end - offset, StandardCharsets.UTF_8).contains("<!DOCTYPE")) return NONE;
        try {
            // Motion Photo XMP is UTF-8. Reject NUL bytes here to rule out alternate encodings.
            for (int i = offset; i < end; i++) if (packet[i] == 0) return NONE;
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setExpandEntityReferences(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setEntityResolver((publicId, systemId) -> { throw new SAXException("External entity"); });
            builder.setErrorHandler(new DefaultHandler() {
                @Override public void error(SAXParseException e) throws SAXException { throw e; }
                @Override public void fatalError(SAXParseException e) throws SAXException { throw e; }
            });
            Document doc = builder.parse(new ByteArrayInputStream(packet, offset, end - offset));
            String flag = field(doc, CAMERA, "MotionPhoto");
            if (flag == null) {
                if (mpvd != null || !"1".equals(field(doc, CAMERA, "MicroVideo"))) return NONE;
                long videoLength = number(field(doc, CAMERA, "MicroVideoOffset"), -1);
                return range(length, videoLength,
                        number(field(doc, CAMERA, "MicroVideoPresentationTimestampUs"), -1));
            }
            if (!"1".equals(flag)) return NONE;
            String version = field(doc, CAMERA, "MotionPhotoVersion");
            if (version != null && !"1".equals(version)) return NONE;
            NodeList directories = doc.getElementsByTagNameNS(CONTAINER, "Directory");
            if (directories.getLength() != 1) return NONE;
            Element directory = (Element) directories.item(0);
            NodeList entries = directory.getElementsByTagNameNS(CONTAINER, "Item");
            if (entries.getLength() == 0) entries = directory.getElementsByTagNameNS(RDF, "li");
            int size = entries.getLength();
            if (size < 2 || size > 32) return NONE;
            Element still = (Element) entries.item(0), movie = (Element) entries.item(size - 1);
            String stillMime = field(still, ITEM, "Mime");
            if (!"Primary".equals(field(still, ITEM, "Semantic"))
                    || (mpvd == null ? !"image/jpeg".equals(stillMime)
                    : !("image/heic".equals(stillMime) || "image/avif".equals(stillMime)))) return NONE;
            if (!"MotionPhoto".equals(field(movie, ITEM, "Semantic"))) return NONE;
            String videoMime = field(movie, ITEM, "Mime");
            if (!"video/mp4".equals(videoMime) && !"video/quicktime".equals(videoMime)) return NONE;
            Clip clip = range(length, number(field(movie, ITEM, "Length"), -1),
                    number(field(doc, CAMERA, "MotionPhotoPresentationTimestampUs"), -1));
            if (clip == null) return NONE;
            if (mpvd != null && (clip.offset != mpvd.payload
                    || number(field(still, ITEM, "Padding"), -1) != mpvd.payload - mpvd.start)) return NONE;
            return clip;
        } catch (Exception malformed) { return NONE; }
    }

    private static Clip range(long total, long videoLength, long timestamp) {
        return videoLength >= 24 && videoLength <= VIDEO_LIMIT && videoLength <= total - 16
                ? new Clip(total - videoLength, videoLength, Math.max(-1, timestamp)) : NONE;
    }

    private static boolean validMovie(Reader source, Clip clip) throws IOException {
        boolean moov = false, mdat = false;
        long end = clip.offset + clip.length, p = clip.offset;
        for (int n = 0; p + 8 <= end && n < 512; n++) {
            Box box = boxAt(source, p, end);
            if (box == null) return false;
            if (box.type == MOOV && box.end - box.payload >= 8) moov = true;
            if (box.type == MDAT && box.end > box.payload) mdat = true;
            p = box.end;
        }
        return p == end && moov && mdat;
    }

    private static final class Box {
        final long start, payload, end;
        final int type;
        final boolean toEnd;
        Box(long start, long payload, long end, int type, boolean toEnd) {
            this.start = start; this.payload = payload; this.end = end; this.type = type; this.toEnd = toEnd;
        }
    }

    private static Box boxAt(Reader source, long start, long limit) throws IOException {
        ByteBuffer data = ByteBuffer.wrap(source.read(start, 8));
        long size = readUInt(data, 4);
        int type = data.getInt(), header = 8;
        boolean toEnd = size == 0;
        if (size == 1) {
            if (limit - start < 16) return null;
            size = ByteBuffer.wrap(source.read(start + 8, 8)).getLong();
            header = 16;
        } else if (toEnd) size = limit - start;
        if (size < header || size > limit - start) return null;
        return new Box(start, start + header, start + size, type, toEnd);
    }

    private static String field(Document doc, String ns, String name) {
        NodeList descriptions = doc.getElementsByTagNameNS(RDF, "Description");
        for (int i = 0; i < descriptions.getLength(); i++) {
            String value = field((Element) descriptions.item(i), ns, name);
            if (value != null) return value;
        }
        return null;
    }

    private static String field(Element item, String ns, String name) {
        if (item.hasAttributeNS(ns, name)) return item.getAttributeNS(ns, name).trim();
        NodeList nodes = item.getElementsByTagNameNS(ns, name);
        return nodes.getLength() > 0 ? nodes.item(0).getTextContent().trim() : null;
    }

    private static boolean startsWith(byte[] bytes, byte[] prefix) {
        if (bytes.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) if (bytes[i] != prefix[i]) return false;
        return true;
    }

    private static long number(String value, long fallback) {
        if (value == null || value.length() > 20) return fallback;
        try { return Long.parseLong(value); }
        catch (NumberFormatException e) { return fallback; }
    }

    private static int tag(String s) { return ByteBuffer.wrap(s.getBytes(StandardCharsets.US_ASCII)).getInt(); }

    private static long readUInt(ByteBuffer data, int bytes) {
        if (bytes < 0 || bytes > 8) throw new IllegalArgumentException("Invalid integer width");
        long value = 0;
        for (int i = 0; i < bytes; i++) value = (value << 8) | (data.get() & 255L);
        if (value < 0) throw new IllegalArgumentException("Unsigned integer overflow");
        return value;
    }

    private static String readCString(ByteBuffer data) {
        int begin = data.position();
        while (data.hasRemaining()) {
            if (data.get() == 0) {
                int end = data.position() - 1;
                return new String(data.array(), data.arrayOffset() + begin, end - begin, StandardCharsets.UTF_8);
            }
        }
        throw new IllegalArgumentException("Unterminated string");
    }
}
