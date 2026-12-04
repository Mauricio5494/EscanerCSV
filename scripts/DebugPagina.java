import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import java.io.*;
import java.util.*;

public class DebugPagina {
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

    static List<Float> detectarColumnas(List<List<Palabra>> filasPalabras, boolean usarCentroX) {
        Set<Float> todosX = new TreeSet<>();
        for (List<Palabra> fp : filasPalabras) for (Palabra p : fp) todosX.add(usarCentroX ? p.centroX() : p.x);
        List<Float> xs = new ArrayList<>(todosX);
        if (xs.isEmpty()) return new ArrayList<>();
        float umbral = 6f;
        List<List<Float>> clusters = new ArrayList<>(); clusters.add(new ArrayList<>()); clusters.get(0).add(xs.get(0));
        for (int i = 1; i < xs.size(); i++) {
            float x = xs.get(i); List<Float> u = clusters.get(clusters.size()-1); float prom=0; for (float v:u) prom+=v; prom/=u.size();
            if (x - prom <= umbral) u.add(x); else { clusters.add(new ArrayList<>()); clusters.get(clusters.size()-1).add(x); }
        }
        List<Float> centros = new ArrayList<>(); for (List<Float> c : clusters) { float s=0; for (float v:c) s+=v; centros.add(s/c.size()); }
        List<Float> fused = new ArrayList<>();
        for (float c : centros) { if (fused.isEmpty() || c - fused.get(fused.size()-1) > 10f) fused.add(c); else { float ant = fused.remove(fused.size()-1); fused.add((ant+c)/2f); } }
        return fused;
    }

    public static void main(String[] args) throws Exception {
        for (String pdfPath : args) {
            System.out.println("=========== " + pdfPath + " ===========");
            try (PDDocument doc = PDDocument.load(new File(pdfPath))) {
                int pagina = 0;
                for (PDPage p : doc.getDocumentCatalog().getPages()) {
                    pagina++;
                    List<Texto> textos = new ArrayList<>();
                    PDFTextStripper stripper = new PDFTextStripper() {
                        @Override protected void processTextPosition(TextPosition pos) {
                            String t = pos.getUnicode();
                            if (t != null && !t.trim().isEmpty()) {
                                Texto tx = new Texto(); tx.texto = t; tx.x = pos.getX(); tx.y = p.getMediaBox().getHeight() - pos.getY();
                                tx.ancho = pos.getWidth(); tx.alto = pos.getHeight(); textos.add(tx);
                            }
                        }
                    };
                    stripper.setStartPage(pagina); stripper.setEndPage(pagina);
                    stripper.getText(doc);
                    textos.sort(Comparator.comparingDouble((Texto t) -> t.y).thenComparingDouble(t -> t.x));

                    List<List<Texto>> filasTexto = agruparEnFilas(textos);
                    List<Float> filasY = new ArrayList<>();
                    for (List<Texto> fila : filasTexto) filasY.add(fila.get(0).y);

                    System.out.println("\n--- Pagina " + pagina + ": " + filasTexto.size() + " filas ---");
                    for (int i = 0; i < filasTexto.size(); i++) {
                        StringBuilder sb = new StringBuilder();
                        for (Texto t : filasTexto.get(i)) sb.append("[").append(t.texto).append("]");
                        System.out.printf("  Fila %2d Y=%.1f gap=%.1f | %s%n", i, filasY.get(i), i>0?filasY.get(i)-filasY.get(i-1):0, sb);
                    }

                    // Bloques por gap Y 20f
                    List<List<List<Texto>>> bloques = new ArrayList<>();
                    List<List<Texto>> actual = new ArrayList<>();
                    for (int i = 0; i < filasTexto.size(); i++) {
                        if (i > 0 && filasY.get(i) - filasY.get(i-1) > 20f) { if (!actual.isEmpty()) bloques.add(actual); actual = new ArrayList<>(); }
                        actual.add(filasTexto.get(i));
                    }
                    if (!actual.isEmpty()) bloques.add(actual);
                    System.out.println("  Bloques (gap>20f): " + bloques.size());
                    for (int b = 0; b < bloques.size(); b++) {
                        List<List<Texto>> bloque = bloques.get(b);
                        List<List<Palabra>> bp = new ArrayList<>();
                        for (List<Texto> fila : bloque) bp.add(aglutinarFila(fila));
                        List<Float> colCentroX = detectarColumnas(bp, true);
                        List<Float> colX = detectarColumnas(bp, false);
                        System.out.printf("    Bloque %d: filas=%d palabrasFilas=%d cols(centroX)=%d cols(x)=%d%n", b, bloque.size(), bp.size(), colCentroX.size(), colX.size());
                        System.out.print("      centroX="); for (float c: colCentroX) System.out.printf("%.1f ", c); System.out.println();
                        System.out.print("      x      ="); for (float c: colX) System.out.printf("%.1f ", c); System.out.println();
                    }
                }
            }
        }
    }
}
