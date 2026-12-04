import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import java.io.*;
import java.util.*;

public class DebugX {
    static class Texto { String texto; float x, y, ancho, alto; float finX(){return x+ancho;} float centroX(){return x+ancho/2f;} }
    static class Palabra { String texto; float x, y, ancho, alto; float finX(){return x+ancho;} float centroX(){return x+ancho/2f;} }

    static List<List<Texto>> agruparEnFilas(List<Texto> textos) {
        List<List<Texto>> filas = new ArrayList<>();
        for (Texto t : textos) {
            boolean agregada = false;
            for (List<Texto> fila : filas) {
                if (Math.abs(fila.get(fila.size()-1).y - t.y) < 3f) { fila.add(t); agregada = true; break; }
            }
            if (!agregada) { List<Texto> nueva = new ArrayList<>(); nueva.add(t); filas.add(nueva); }
        }
        for (List<Texto> fila : filas) fila.sort(Comparator.comparingDouble((Texto t) -> t.x));
        return filas;
    }

    static List<Palabra> aglutinarFila(List<Texto> fila) {
        List<Palabra> palabras = new ArrayList<>();
        if (fila.isEmpty()) return palabras;
        StringBuilder sb = new StringBuilder(); float xInicio = fila.get(0).x; float y = fila.get(0).y;
        float altoMax = fila.get(0).alto; Texto ultimo = null;
        for (Texto f : fila) {
            if (ultimo != null) {
                float gap = f.x - ultimo.finX();
                if (gap <= 2f) { sb.append(f.texto); altoMax = Math.max(altoMax, f.alto); }
                else { palabras.add(crear(sb.toString(), xInicio, y, ultimo.finX() - xInicio, altoMax)); sb.setLength(0); sb.append(f.texto); xInicio = f.x; altoMax = f.alto; }
            } else { sb.append(f.texto); }
            ultimo = f;
        }
        if (sb.length() > 0 && ultimo != null) palabras.add(crear(sb.toString(), xInicio, y, ultimo.finX() - xInicio, altoMax));
        return palabras;
    }
    static Palabra crear(String t, float x, float y, float a, float h){ Palabra p=new Palabra(); p.texto=t; p.x=x; p.y=y; p.ancho=a; p.alto=h; return p; }

    public static void main(String[] args) throws Exception {
        String pdfPath = args[0];
        int paginaObjetivo = args.length > 1 ? Integer.parseInt(args[1]) : 2;
        try (PDDocument doc = PDDocument.load(new File(pdfPath))) {
            int pagina = 0;
            for (PDPage p : doc.getDocumentCatalog().getPages()) {
                pagina++;
                if (pagina != paginaObjetivo) continue;
                List<Texto> textos = new ArrayList<>();
                PDFTextStripper stripper = new PDFTextStripper() {
                    @Override protected void processTextPosition(TextPosition pos) {
                        String t = pos.getUnicode();
                        if (t != null && !t.trim().isEmpty()) {
                            Texto tx = new Texto(); tx.texto = t; tx.x = pos.getX();
                            tx.y = p.getMediaBox().getHeight() - pos.getY();
                            tx.ancho = pos.getWidth(); tx.alto = pos.getHeight(); textos.add(tx);
                        }
                    }
                };
                stripper.setStartPage(pagina); stripper.setEndPage(pagina);
                stripper.getText(doc);
                textos.sort(Comparator.comparingDouble((Texto t) -> t.y).thenComparingDouble(t -> t.x));

                List<List<Texto>> filasTexto = agruparEnFilas(textos);
                System.out.println("Pagina " + pagina + ": " + filasTexto.size() + " filas");
                for (int fi = 0; fi < filasTexto.size(); fi++) {
                    List<Palabra> palabras = aglutinarFila(filasTexto.get(fi));
                    System.out.printf("  Fila %2d Y=%.1f (%d palabras): ", fi, filasTexto.get(fi).get(0).y, palabras.size());
                    for (Palabra pw : palabras) {
                        System.out.printf("[%s:X=%.1f,C=%.1f] ", pw.texto, pw.x, pw.centroX());
                    }
                    System.out.println();
                }
            }
        }
    }
}
