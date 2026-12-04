import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import java.io.*;
import java.util.*;

public class AnalisisX {
    static class Frag { String t; float x, y, w, h; int pag;
        Frag(String t,float x,float y,float w,float h,int p){this.t=t;this.x=x;this.y=y;this.w=w;this.h=h;this.pag=p;}
        float finX(){return x+w;} float centroX(){return x+w/2f;}
    }
    public static void main(String[] args) throws Exception {
        String pdfPath = "/home/sparky/Descargas/CCAA 2 - tabla auxiliar.pdf";
        List<Frag> todos = new ArrayList<>();
        try (PDDocument doc = PDDocument.load(new File(pdfPath))) {
            for (int i = 0; i < doc.getNumberOfPages(); i++) {
                PDPage pg = doc.getPage(i);
                float alto = (float) pg.getMediaBox().getHeight();
                final int p = i;
                PDFTextStripper s = new PDFTextStripper() {
                    protected void processTextPosition(TextPosition pos) {
                        String tx = pos.getUnicode();
                        if (tx != null && !tx.trim().isEmpty())
                            todos.add(new Frag(tx, (float)pos.getX(), alto-(float)pos.getY(), (float)pos.getWidth(), (float)pos.getHeight(), p));
                    }
                };
                s.setStartPage(i+1); s.setEndPage(i+1); s.getText(doc);
            }
        }
        todos.sort(Comparator.comparingInt((Frag f)->f.pag).thenComparingDouble(f->f.y).thenComparingDouble(f->f.x));
        // Aglutinar en palabras con gap <= 2px
        List<Frag> palabras = new ArrayList<>();
        int pagActual = -1; Frag ultimo = null;
        StringBuilder sb = new StringBuilder(); float xInicio=0, y=0, altoMax=0;
        for (Frag f : todos) {
            if (f.pag != pagActual) { pagActual = f.pag; ultimo = null; sb.setLength(0); continue; }
            if (ultimo != null) {
                float gap = f.x - ultimo.finX();
                if (gap <= 2f) { sb.append(f.t); altoMax = Math.max(altoMax, f.h); }
                else {
                    palabras.add(new Frag(sb.toString(), xInicio, y, ultimo.finX()-xInicio, altoMax, pagActual));
                    sb.setLength(0); sb.append(f.t); xInicio = f.x; altoMax = f.h;
                }
            } else { sb.append(f.t); xInicio = f.x; y = f.y; altoMax = f.h; }
            ultimo = f;
        }
        if (sb.length() > 0) palabras.add(new Frag(sb.toString(), xInicio, y, ultimo.finX()-xInicio, altoMax, pagActual));

        List<Float> centros = new ArrayList<>();
        for (Frag fp : palabras) centros.add(fp.centroX());
        Collections.sort(centros);
        System.out.println("Total palabras: " + palabras.size());
        System.out.println("=== Distribución de centros X (agrupados por proximidad 0.5px) ===");
        int i = 0;
        while (i < centros.size()) {
            float v = centros.get(i);
            int count = 0;
            float suma = 0;
            int j = i;
            while (j < centros.size() && Math.abs(centros.get(j) - v) <= 0.5f) { suma += centros.get(j); count++; j++; }
            System.out.printf("  X=%.1f  palabras=%d%n", suma/count, count);
            i = j;
        }
        System.out.println("\n=== Gaps grandes entre grupos de centros X (>8px) ===");
        // Recompute cluster centers
        List<Float> clusterCentros = new ArrayList<>();
        i = 0;
        while (i < centros.size()) {
            float v = centros.get(i);
            float suma = 0; int count = 0;
            int j = i;
            while (j < centros.size() && Math.abs(centros.get(j) - v) <= 0.5f) { suma += centros.get(j); count++; j++; }
            clusterCentros.add(suma/count);
            i = j;
        }
        for (int k = 1; k < clusterCentros.size(); k++) {
            float g = clusterCentros.get(k) - clusterCentros.get(k-1);
            if (g > 8f) System.out.printf("  %.1f -> %.1f  gap=%.1f%n", clusterCentros.get(k-1), clusterCentros.get(k), g);
        }
    }
}
