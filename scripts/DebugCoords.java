import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import java.io.File;
import java.util.*;

public class DebugCoords {
    static class Texto { String texto; float x, y, ancho, alto; }

    public static void main(String[] args) throws Exception {
        if (args.length < 2) {
            System.out.println("Uso: java DebugCoords <archivo.pdf> <numeroPagina>");
            return;
        }
        String pdfPath = args[0];
        int pagina = Integer.parseInt(args[1]);

        try (PDDocument doc = PDDocument.load(new File(pdfPath))) {
            PDPage pdPage = doc.getPage(pagina - 1);
            float altoPagina = pdPage.getMediaBox().getHeight();

            List<Texto> textos = new ArrayList<>();
            PDFTextStripper stripper = new PDFTextStripper() {
                @Override protected void processTextPosition(TextPosition pos) {
                    String t = pos.getUnicode();
                    if (t != null && !t.trim().isEmpty()) {
                        Texto tx = new Texto();
                        tx.texto = t;
                        tx.x = pos.getX();
                        tx.y = altoPagina - pos.getY();
                        tx.ancho = pos.getWidth();
                        tx.alto = pos.getHeight();
                        textos.add(tx);
                    }
                }
            };
            stripper.setStartPage(pagina);
            stripper.setEndPage(pagina);
            stripper.getText(doc);

            // Agrupar en filas por Y (umbral 3f)
            textos.sort(Comparator.comparingDouble((Texto t) -> t.y).thenComparingDouble(t -> t.x));
            List<List<Texto>> filas = new ArrayList<>();
            for (Texto t : textos) {
                boolean agregada = false;
                for (List<Texto> fila : filas) {
                    if (Math.abs(fila.get(fila.size()-1).y - t.y) < 3f) { fila.add(t); agregada = true; break; }
                }
                if (!agregada) { List<Texto> nueva = new ArrayList<>(); nueva.add(t); filas.add(nueva); }
            }
            for (List<Texto> fila : filas) fila.sort(Comparator.comparingDouble((Texto t) -> t.x));

            System.out.println("=== Página " + pagina + ": " + filas.size() + " filas (alto=" + altoPagina + ") ===");
            for (int i = 0; i < filas.size(); i++) {
                List<Texto> fila = filas.get(i);
                float y = fila.get(0).y;
                StringBuilder sb = new StringBuilder();
                sb.append(String.format("Fila %d (Y=%.1f): ", i, y));
                for (Texto t : fila) {
                    sb.append(String.format("[X=%.1f W=%.1f]%s ", t.x, t.ancho, t.texto));
                }
                System.out.println(sb);
            }
        }
    }
}
