import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import java.io.*;
import java.util.*;

public class DiagnosticoPrimerasLineas {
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

        // Aglutinar en palabras con gap <= 2px por página
        List<Frag> palabras = new ArrayList<>();
        int pagActual = -1; Frag ultimo = null;
        StringBuilder sb = new StringBuilder(); float xInicio=0, y=0, altoMax=0;
        for (Frag f : todos) {
            if (f.pag != pagActual) {
                if (sb.length() > 0 && ultimo != null)
                    palabras.add(new Frag(sb.toString(), xInicio, y, ultimo.finX()-xInicio, altoMax, pagActual));
                pagActual = f.pag; ultimo = null; sb.setLength(0);
            }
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
        if (sb.length() > 0 && ultimo != null)
            palabras.add(new Frag(sb.toString(), xInicio, y, ultimo.finX()-xInicio, altoMax, pagActual));

        // Agrupar en líneas por Y
        List<List<Frag>> lineas = new ArrayList<>();
        List<Frag> actual = new ArrayList<>();
        for (Frag p : palabras) {
            if (!actual.isEmpty() && Math.abs(p.y - actual.get(actual.size()-1).y) >= 3f) {
                actual.sort(Comparator.comparingDouble(f -> f.x));
                lineas.add(actual);
                actual = new ArrayList<>();
            }
            actual.add(p);
        }
        if (!actual.isEmpty()) {
            actual.sort(Comparator.comparingDouble(f -> f.x));
            lineas.add(actual);
        }

        System.out.println("Total líneas: " + lineas.size());
        System.out.println("\n=== PRIMERAS 25 LÍNEAS ===");
        for (int i = 0; i < Math.min(25, lineas.size()); i++) {
            List<Frag> linea = lineas.get(i);
            StringBuilder sb2 = new StringBuilder();
            sb2.append(String.format("L%02d [pag%d Y=%.1f]: ", i+1, linea.get(0).pag, linea.get(0).y));
            for (Frag f : linea) {
                sb2.append(String.format("[%s@X=%.0f] ", f.t, f.x));
            }
            System.out.println(sb2);
        }
    }
}
