package com.stepx.swipegallery;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class MotionPhotoMetadataTest {
    private static final String XML = "<x:xmpmeta xmlns:x='adobe:ns:meta/' "
            + "xmlns:r='http://www.w3.org/1999/02/22-rdf-syntax-ns#' "
            + "xmlns:cam='http://ns.google.com/photos/1.0/camera/' "
            + "xmlns:ct='http://ns.google.com/photos/1.0/container/' "
            + "xmlns:item='http://ns.google.com/photos/1.0/container/item/'>"
            + "<r:RDF><r:Description %s>%s</r:Description></r:RDF></x:xmpmeta>";
    private static final byte[] MOVIE = join(box("ftyp", ascii("isom0000")), box("mdat", new byte[96]),
            box("moov", box("mvhd", new byte[8])));
    private static int checks;

    private static void check(boolean ok) {
        if (!ok) throw new AssertionError("MotionPhotoMetadata check " + (checks + 1));
        checks++;
    }

    private static byte[] modern(String still, int length, int padding, String extra) {
        return ascii(String.format(XML, "cam:MotionPhoto='1' cam:MotionPhotoVersion='1' "
                + "cam:MotionPhotoPresentationTimestampUs='843021' " + extra,
                "<ct:Directory><r:Seq><r:li r:parseType='Resource'><ct:Item item:Mime='" + still
                + "' item:Semantic='Primary' item:Padding='" + padding + "'/></r:li>"
                + "<r:li r:parseType='Resource'><ct:Item item:Mime='video/mp4' item:Semantic='MotionPhoto' "
                + "item:Length='" + length + "'/></r:li></r:Seq></ct:Directory>"));
    }

    private static byte[] jpeg(byte[] xmp, byte[] movie) {
        byte[] app1 = join(ascii("http://ns.adobe.com/xap/1.0/\0"), xmp);
        int length = app1.length + 2;
        return join(new byte[]{(byte) 255, (byte) 216, (byte) 255, (byte) 225,
                (byte) (length >> 8), (byte) length}, app1,
                new byte[]{(byte) 255, (byte) 217}, movie);
    }

    private static byte[] heic(byte[] xmp, byte[] movie, boolean external) {
        byte[] ftyp = box("ftyp", ascii("heic0000"));
        byte[] infe = box("infe", join(i(2 << 24), h(42), h(0), ascii("mimeXMP\0application/rdf+xml\0\0")));
        byte[] iinf = box("iinf", join(i(0), h(1), infe));
        byte[] loc = join(i(1 << 24), new byte[]{0x44, 0}, h(1), h(42),
                h(external ? 0 : 1), h(0), h(1), i(0), i(xmp.length));
        byte[] idat = external ? new byte[0] : box("idat", xmp);
        byte[] meta = box("meta", join(i(0), iinf, box("iloc", loc), idat));
        byte[] mdat = external ? box("mdat", xmp) : new byte[0];
        if (external) {
            // The method-0 XMP extent begins at the absolute mdat payload offset.
            ByteBuffer.wrap(loc).putInt(loc.length - 8, ftyp.length + meta.length + 8);
            meta = box("meta", join(i(0), iinf, box("iloc", loc)));
        }
        return join(ftyp, meta, mdat, box("mpvd", movie));
    }

    private static byte[] box(String kind, byte[] bytes) {
        return join(i(8 + bytes.length), ascii(kind), bytes);
    }
    private static byte[] ascii(String s) { return s.getBytes(StandardCharsets.UTF_8); }
    private static byte[] h(int n) { return ByteBuffer.allocate(2).putShort((short) n).array(); }
    private static byte[] i(int n) { return ByteBuffer.allocate(4).putInt(n).array(); }
    private static byte[] join(byte[]... arrays) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : arrays) out.write(part, 0, part.length);
        return out.toByteArray();
    }
    private static MotionPhotoMetadata.Clip read(byte[] bytes) throws IOException {
        return MotionPhotoMetadata.find((pos, count) -> {
            if (pos < 0 || pos + count > bytes.length || count > 1_048_576)
                throw new IOException("Unbounded read");
            return Arrays.copyOfRange(bytes, (int) pos, (int) pos + count);
        }, bytes.length);
    }

    public static void main(String[] args) throws Exception {
        byte[] candidate = jpeg(modern("image/jpeg", MOVIE.length, 0, ""), MOVIE);
        MotionPhotoMetadata.Clip clip = read(candidate);
        check(clip != null);
        check(clip.offset == candidate.length - MOVIE.length);
        check(clip.length == MOVIE.length);
        check(clip.presentationUs == 843021);
        check(read(jpeg(modern("image/jpeg", MOVIE.length + 1, 0, ""), MOVIE)) == null);
        check(read(jpeg(modern("image/jpeg", MOVIE.length, 0, ""), new byte[0])) == null);
        check(read(jpeg(ascii(String.format(XML, "cam:MotionPhoto='0' cam:MicroVideo='1' "
                + "cam:MicroVideoOffset='" + MOVIE.length + "'", "")), MOVIE)) == null);
        byte[] legacy = ascii(String.format(XML, "cam:MicroVideo='1' cam:MicroVideoOffset='" + MOVIE.length
                + "' cam:MicroVideoPresentationTimestampUs='-1'", ""));
        check(read(jpeg(legacy, MOVIE)).presentationUs == -1);
        check(read(jpeg(ascii(String.format(XML, "", "")), MOVIE)) == null);
        check(read(jpeg(modern("image/jpeg", MOVIE.length, 0, ""),
                join(box("ftyp", ascii("isom0000")), new byte[MOVIE.length - 16]))) == null);
        check(read(jpeg(join(ascii("<!DOCTYPE root SYSTEM 'file:///not-read'>"), legacy), MOVIE)) == null);
        byte[] heic = heic(modern("image/heic", MOVIE.length, 8, ""), MOVIE, false);
        check(read(heic).offset == heic.length - MOVIE.length);
        check(read(heic(modern("image/heic", MOVIE.length, 8, ""), MOVIE, true)).length == MOVIE.length);
        check(read(heic(modern("image/heic", MOVIE.length, 0, ""), MOVIE, true)) == null);
        check(read(heic(modern("image/heic", MOVIE.length + 1, 8, ""), MOVIE, false)) == null);
        check(read(heic(modern("image/jpeg", MOVIE.length, 8, ""), MOVIE, false)) == null);
        check(read(join(heic, new byte[1])) == null);
        check(read(new byte[49]) == null);
        System.out.println("MotionPhotoMetadata: " + checks + " checks passed");
    }
}
