import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import java.io.*;
import java.util.*;
import java.util.stream.*;

/**
 * Analiza la distribución de coordenadas Y del PDF para entender la fragmentación de filas.
 */
public class AnalisisY {
    public static void main(String[] args) throws Exception {
        String pdfPath = "/home/sparky/Descargas/CCAA 2 - tabla auxiliar.pdf";

        List<Float> ys = new ArrayList<>();
        try (PDDocument doc = PDDocument.load(new File(pdfPath))) {
            for (int i = 0; i < doc.getNumberOfPages(); i++) {
                PDPage pagina = doc.getPage(i);
                float altoPagina = (float) pagina.getMediaBox().getHeight();
                PDFTextStripper stripper = new PDFTextStripper() {
                    @Override
                    protected void processTextPosition(TextPosition position) {
                        String texto = position.getUnicode();
                        if (texto != null && !texto.trim().isEmpty()) {
                            ys.add(altoPagina - (float) position.getY());
                        }
                    }
                };
                stripper.setStartPage(i + 1);
                stripper.setEndPage(i + 1);
                stripper.getText(doc);
            }
        }

        System.out.println("Total fragmentos: " + ys.size());
        ys.sort(Comparator.naturalOrder());

        // Agrupar Y únicos con redondeo a 1 decimal
        Map<Float, Integer> conteoY = new TreeMap<>();
        for (float y : ys) {
            float key = Math.round(y * 10) / 10f;
            conteoY.put(key, conteoY.getOrDefault(key, 0) + 1);
        }

        System.out.println("\n=== Y únicos (redondeados a 0.1) con conteo ===");
        int totalGrupos = 0;
        for (Map.Entry<Float, Integer> e : conteoY.entrySet()) {
            totalGrupos++;
            if (totalGrupos <= 60) {
                System.out.printf("Y=%8.1f  fragmentos=%d%n", e.getKey(), e.getValue());
            }
        }
        System.out.println("Total grupos Y: " + totalGrupos);

        // Detectar gaps grandes entre Y consecutivos
        List<Float> yOrdenados = new ArrayList<>(conteoY.keySet());
        System.out.println("\n=== Gaps grandes entre filas Y (mayor a 12 px) ===");
        for (int i = 1; i < yOrdenados.size(); i++) {
            float gap = yOrdenados.get(i) - yOrdenados.get(i - 1);
            if (gap > 12f) {
                System.out.printf("Y_prev=%8.1f  Y_sig=%8.1f  gap=%.2f  (fragmentos_prev=%d, fragmentos_sig=%d)%n",
                    yOrdenados.get(i-1), yOrdenados.get(i), gap,
                    conteoY.get(yOrdenados.get(i-1)), conteoY.get(yOrdenados.get(i)));
            }
        }
    }
}
