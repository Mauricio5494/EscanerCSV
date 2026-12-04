import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import java.io.*;
import java.util.*;

public class ExtraerLineasPdf {
    public static void main(String[] args) throws Exception {
        String pdfPath = args.length>0?args[0]:System.getProperty("user.home")+"/Descargas/CCAA 2 - tabla auxiliar.pdf";
        try (PDDocument doc = PDDocument.load(new File(pdfPath))) {
            PDFTextStripper stripper = new PDFTextStripper();
            String texto = stripper.getText(doc);
            int i=0;
            for (String linea : texto.lines().toList()) {
                String l = linea.trim();
                if (!l.isEmpty()) {
                    System.out.printf("%3d: %s%n", i, l);
                    i++;
                }
            }
            System.out.println("TOTAL lineas: "+i);
        }
    }
}
