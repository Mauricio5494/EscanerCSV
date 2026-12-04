import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.*;
import java.io.*;
import java.util.*;

/**
 * Replica el algoritmo de PdfTableUtils.kt + ExportManager.generarXlsxDesdePdf
 * en Java standalone para validar contra PDFs reales sin depender de Android.
 * Extrae texto con coordenadas, agrupa filas por Y, aglutina palabras por X,
 * divide en bloques por gap vertical Y, detecta columnas por clustering adaptativo,
 * asigna a celdas y genera XLSX.
 */
public class TestAlgoritmoPdf {

    static class Texto { String texto; float x, y, ancho, alto; float finX(){return x+ancho;} }
    static class Palabra { String texto; float x, y, ancho, alto; float centroX(){return x+ancho/2f;} float finX(){return x+ancho;} }

    static float mediana(List<Float> l) {
        if (l.isEmpty()) return 0f;
        List<Float> s = new ArrayList<>(l); Collections.sort(s);
        int n = s.size();
        return (n % 2 == 1) ? s.get(n/2) : (s.get(n/2-1) + s.get(n/2)) / 2f;
    }

    static float promedio(List<Float> l) { float s=0; for (float v:l) s+=v; return s/l.size(); }

    /** Detecta columnas probando tanto centroX como borde izquierdo x, y se queda con el
     *  resultado que detecte más columnas válidas. Esto cubre tanto columnas alineadas a
     *  izquierda (x constante) como centradas (centroX constante). */
    static List<Float> detectarColumnasBloque(List<List<Palabra>> filasPalabras) {
        List<Float> porCentroX = detectarColumnasPorRango(filasPalabras, true);
        List<Float> porX = detectarColumnasPorRango(filasPalabras, false);
        // Elegir el que detecte más columnas (ambos necesitan >= 2 para ser válidos)
        if (porCentroX.size() >= porX.size() && porCentroX.size() >= 2) return porCentroX;
        if (porX.size() >= 2) return porX;
        return porCentroX.size() >= 2 ? porCentroX : porX;
    }

    /** Clustering sobre una sola característica (centroX si usarCentroX=true, borde izquierdo x si false). */
    private static List<Float> detectarColumnasPorRango(List<List<Palabra>> filasPalabras, boolean usarCentroX) {
        Set<Float> todosX = new TreeSet<>();
        for (List<Palabra> fp : filasPalabras) {
            for (Palabra pw : fp) {
                todosX.add(usarCentroX ? pw.centroX() : pw.x);
            }
        }
        List<Float> xs = new ArrayList<>(todosX);
        if (xs.isEmpty()) return emptyList();

        // Paso 1: clustering estrecho con umbral fijo 6f
        List<Float> clusters = new ArrayList<>();
        List<Float> actual = new ArrayList<>(); actual.add(xs.get(0));
        for (int i = 1; i < xs.size(); i++) {
            float x = xs.get(i);
            float prom = 0; for (float v : actual) prom += v; prom /= actual.size();
            if (x - prom <= 6f) actual.add(x);
            else { clusters.add(promedio(actual)); actual = new ArrayList<>(); actual.add(x); }
        }
        clusters.add(promedio(actual));

        // Paso 2: fusionar clusters muy cercanos (< 10f) -> misma columna
        List<Float> fused = new ArrayList<>();
        for (float c : clusters) {
            if (fused.isEmpty() || c - fused.get(fused.size() - 1) > 10f) fused.add(c);
            else { float ant = fused.remove(fused.size() - 1); fused.add((ant + c) / 2f); }
        }
        clusters = fused;

        // Paso 3: filtrar por frecuencia mínima (columna real aparece en varias filas)
        int minFilasParaColumna = 3;
        List<Float> columnasFinales = new ArrayList<>();
        for (float c : clusters) {
            int filasConCluster = 0;
            for (List<Palabra> fp : filasPalabras) {
                boolean tiene = false;
                for (Palabra pw : fp) {
                    float v = usarCentroX ? pw.centroX() : pw.x;
                    if (Math.abs(v - c) <= 10f) { tiene = true; break; }
                }
                if (tiene) filasConCluster++;
            }
            if (filasConCluster >= minFilasParaColumna) columnasFinales.add(c);
        }
        if (columnasFinales.isEmpty() && !clusters.isEmpty()) columnasFinales = clusters;
        return columnasFinales;
    }

    static List<Float> emptyList() { return Collections.emptyList(); }

    /** Agluttina fragmentos de una fila en palabras (gap X <= 2f). */
    static List<Palabra> aglutinarFila(List<Texto> fila) {
        List<Palabra> palabras = new ArrayList<>();
        if (fila.isEmpty()) return palabras;
        StringBuilder sb = new StringBuilder(); float xInicio=0, y=0, altoMax=0; Texto ultimo=null;
        for (Texto f : fila) {
            if (ultimo != null) {
                float gap = f.x - ultimo.finX();
                if (gap <= 2f) { sb.append(f.texto); altoMax = Math.max(altoMax, f.alto); }
                else {
                    Palabra pw = new Palabra();
                    pw.texto = sb.toString(); pw.x = xInicio; pw.y = y; pw.ancho = ultimo.finX()-xInicio; pw.alto = altoMax;
                    palabras.add(pw);
                    sb.setLength(0); sb.append(f.texto); xInicio = f.x; altoMax = f.alto; y = f.y;
                }
            } else { sb.append(f.texto); xInicio = f.x; altoMax = f.alto; y = f.y; }
            ultimo = f;
        }
        if (sb.length() > 0 && ultimo != null) {
            Palabra pw = new Palabra();
            pw.texto = sb.toString(); pw.x = xInicio; pw.y = y; pw.ancho = ultimo.finX()-xInicio; pw.alto = altoMax;
            palabras.add(pw);
        }
        return palabras;
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            System.out.println("Uso: java TestAlgoritmoPdf <archivo.pdf> [archivo2.pdf ...]");
            return;
        }
        for (String pdfPath : args) {
            System.out.println("=== " + pdfPath + " ===");
            try (PDDocument doc = PDDocument.load(new File(pdfPath))) {
                int pagina = 0;
                for (PDPage p : doc.getDocumentCatalog().getPages()) {
                    pagina++;
                    List<Texto> textos = new ArrayList<>();
                    PDFTextStripper stripper = new PDFTextStripper() {
                        @Override protected void processTextPosition(TextPosition pos) {
                            String t = pos.getUnicode();
                            if (t != null && !t.trim().isEmpty()) {
                                float altoPag = p.getMediaBox().getHeight();
                                Texto tx = new Texto();
                                tx.texto = t; tx.x = pos.getX(); tx.y = altoPag - pos.getY();
                                tx.ancho = pos.getWidth(); tx.alto = pos.getHeight();
                                textos.add(tx);
                            }
                        }
                    };
                    stripper.setStartPage(pagina); stripper.setEndPage(pagina);
                    stripper.getText(doc);
                    textos.sort(Comparator.comparingDouble((Texto t) -> t.y).thenComparingDouble(t -> t.x));

                    // 1. Agrupar filas por Y (umbral 3)
                    List<List<Texto>> filas = new ArrayList<>();
                    for (Texto t : textos) {
                        boolean agregada = false;
                        for (List<Texto> fila : filas) {
                            Texto ultima = fila.get(fila.size()-1);
                            if (Math.abs(ultima.y - t.y) < 3f) { fila.add(t); agregada = true; break; }
                        }
                        if (!agregada) { List<Texto> nueva = new ArrayList<>(); nueva.add(t); filas.add(nueva); }
                    }
                    for (List<Texto> fila : filas) fila.sort(Comparator.comparingDouble(t -> t.x));

                    // Y representativo de cada fila (primer texto)
                    List<Float> filasY = new ArrayList<>();
                    for (List<Texto> fila : filas) {
                        filasY.add(fila.get(0).y);
                    }

                    // 1b. Dividir filas en bloques por gap vertical Y (umbral 10f)
                    List<List<List<Texto>>> bloquesFilas = new ArrayList<>();
                    List<List<Texto>> bloqueActual = new ArrayList<>();
                    for (int i = 0; i < filas.size(); i++) {
                        if (i > 0 && filasY.get(i) - filasY.get(i - 1) > 20f) {
                            if (!bloqueActual.isEmpty()) bloquesFilas.add(bloqueActual);
                            bloqueActual = new ArrayList<>();
                        }
                        bloqueActual.add(filas.get(i));
                    }
                    if (!bloqueActual.isEmpty()) bloquesFilas.add(bloqueActual);

                    // 2. Agluttinar palabras por bloque
                    List<List<List<Palabra>>> bloquesPalabras = new ArrayList<>();
                    for (List<List<Texto>> bloqueFilas : bloquesFilas) {
                        List<List<Palabra>> bloquePalabras = new ArrayList<>();
                        for (List<Texto> fila : bloqueFilas) {
                            bloquePalabras.add(aglutinarFila(fila));
                        }
                        bloquesPalabras.add(bloquePalabras);
                    }
                    System.out.println("    Num bloques=" + bloquesPalabras.size() + " tamanos=" + bloquesPalabras.stream().mapToInt(List::size).toArray());

                    // 3. Detectar columnas por bloque independiente, elegir el mejor (filas × columnas)
                    List<List<Palabra>> filasGanadoras = null;
                    List<Float> limitesGanadores = null;
                    int mejorPuntaje = -1;

                    for (List<List<Palabra>> bloquePalabras : bloquesPalabras) {
                        if (bloquePalabras.size() < 3) continue; // necesita al menos 3 filas para ser tabla real
                        List<Float> columnas = detectarColumnasBloque(bloquePalabras);
                        if (columnas.size() < 2) continue; // necesita al menos 2 columnas
                        int puntaje = bloquePalabras.size() * columnas.size();
                        System.out.println("    Bloque: filas=" + bloquePalabras.size() + " columnas_detectadas=" + columnas.size() + " puntaje=" + puntaje + " posiciones=" + columnas);
                        // Debug: mostrar centroX ordenados de las palabras del bloque
                        Set<Float> debugX = new TreeSet<>();
                        for (List<Palabra> fp : bloquePalabras) for (Palabra pw : fp) debugX.add(pw.centroX());
                        List<Float> debugXs = new ArrayList<>(debugX);
                        System.out.println("      centroX unicos (" + debugXs.size() + "): " + debugXs.subList(0, Math.min(20, debugXs.size())));
                        if (puntaje > mejorPuntaje) {
                            mejorPuntaje = puntaje;
                            filasGanadoras = bloquePalabras;
                            limitesGanadores = columnas;
                        }
                    }

                    // Fallback: si no hay bloque válido, usar todas las filas juntas
                    List<List<Palabra>> filasParaGrid;
                    List<Float> limitesColumna;
                    if (filasGanadoras != null) {
                        filasParaGrid = filasGanadoras;
                        limitesColumna = limitesGanadores;
                    } else {
                        List<List<Palabra>> todasFilas = new ArrayList<>();
                        for (List<Texto> fila : filas) todasFilas.add(aglutinarFila(fila));
                        filasParaGrid = todasFilas;
                        limitesColumna = detectarColumnasBloque(todasFilas);
                    }

                    int numColumnas = limitesColumna.size();

                    // 4. Asignar palabras a celdas.
                    // Estrategia: asignar por rank (i-ésima palabra ordenada por X -> i-ésima columna).
                    // Es más robusto que centroX para encabezados de texto, donde palabras adyacentes
                    // pueden tener centroX cercano pero pertenecen a columnas distintas.
                    List<List<String>> grid = new ArrayList<>();
                    for (List<Palabra> fp : filasParaGrid) {
                        // fp ya viene ordenada por x (aglutinarFila preserva el orden de entrada)
                        List<String> row = new ArrayList<>(Collections.nCopies(numColumnas, ""));
                        for (int i = 0; i < fp.size() && i < numColumnas; i++) {
                            String val = row.get(i);
                            row.set(i, (val.isEmpty() ? fp.get(i).texto : val + " " + fp.get(i).texto));
                        }
                        // Si hay más palabras que columnas, concatenar las sobrantes en la última
                        if (fp.size() > numColumnas) {
                            StringBuilder sb = new StringBuilder(row.get(numColumnas - 1));
                            for (int i = numColumnas; i < fp.size(); i++) {
                                if (sb.length() > 0) sb.append(' ');
                                sb.append(fp.get(i).texto);
                            }
                            row.set(numColumnas - 1, sb.toString());
                        }
                        grid.add(row);
                    }

                    // 5. Generar XLSX
                    String nombreBase = new File(pdfPath).getName().replace(".pdf","");
                    String outPath = "/tmp/validacion_" + nombreBase + "_p" + pagina + ".xlsx";
                    try (XSSFWorkbook wb = new XSSFWorkbook()) {
                        XSSFSheet sheet = wb.createSheet("Hoja" + pagina);
                        Font fontBase = wb.createFont(); fontBase.setFontName("Trebuchet MS"); fontBase.setFontHeight((short)200);
                        Font fontEnc = wb.createFont(); fontEnc.setFontName("Trebuchet MS"); fontEnc.setFontHeight((short)220); fontEnc.setBold(true);
                        CellStyle headerStyle = wb.createCellStyle();
                        headerStyle.setFont(fontEnc); headerStyle.setFillForegroundColor(new XSSFColor(new byte[]{(byte)0xFF,(byte)0x4C,(byte)0xAF}));
                        headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
                        headerStyle.setBorderBottom(BorderStyle.THIN); headerStyle.setBorderTop(BorderStyle.THIN);
                        headerStyle.setBorderLeft(BorderStyle.THIN); headerStyle.setBorderRight(BorderStyle.THIN);
                        headerStyle.setAlignment(HorizontalAlignment.CENTER); headerStyle.setVerticalAlignment(VerticalAlignment.CENTER);

                        List<CellRangeAddress> merged = new ArrayList<>();
                        Set<String> ocupadas = new HashSet<>();

                        for (int fi = 0; fi < grid.size(); fi++) {
                            List<String> row = grid.get(fi);
                            Row poiRow = sheet.createRow(fi);
                            for (int ci = 0; ci < numColumnas; ci++) {
                                String val = row.get(ci);
                                Cell cell = poiRow.createCell(ci); cell.setCellValue(val);
                                CellStyle style = wb.createCellStyle();
                                style.setFont(fi == 0 ? fontEnc : fontBase);
                                style.setBorderBottom(BorderStyle.THIN); style.setBorderTop(BorderStyle.THIN);
                                style.setBorderLeft(BorderStyle.THIN); style.setBorderRight(BorderStyle.THIN);
                                style.setVerticalAlignment(VerticalAlignment.CENTER);
                                style.setAlignment(fi == 0 || val.matches("-?\\d+(\\.\\d+)?,?\\d*") ? HorizontalAlignment.CENTER : HorizontalAlignment.CENTER);
                                cell.setCellStyle(style);

                                if (!val.isEmpty()) {
                                    int fin = ci;
                                    for (int k = ci + 1; k < numColumnas; k++) {
                                        if (row.get(k).isEmpty()) fin = k; else break;
                                    }
                                    if (fin > ci) {
                                        merged.add(new CellRangeAddress(fi, fi, ci, fin));
                                        for (int c = ci; c <= fin; c++) ocupadas.add(fi + "," + c);
                                    }
                                }
                            }
                        }

                        for (int ci = 0; ci < numColumnas; ci++) {
                            int start = -1; String startVal = "";
                            for (int fi = 0; fi < grid.size(); fi++) {
                                String val = grid.get(fi).get(ci);
                                if (start >= 0) {
                                    if (val.isEmpty() || val.equals(startVal)) continue;
                                    else {
                                        if (fi - 1 - start >= 1) {
                                            boolean solap = false;
                                            for (int r = start; r <= fi - 1; r++) if (ocupadas.contains(r + "," + ci)) { solap = true; break; }
                                            if (!solap) { merged.add(new CellRangeAddress(start, fi - 1, ci, ci)); for (int r = start; r <= fi - 1; r++) ocupadas.add(r + "," + ci); }
                                        }
                                        start = -1; startVal = "";
                                    }
                                }
                                if (!val.isEmpty()) { start = fi; startVal = val; }
                            }
                            if (start >= 0 && grid.size() - 1 - start >= 1) {
                                boolean solap = false;
                                for (int r = start; r <= grid.size() - 1; r++) if (ocupadas.contains(r + "," + ci)) { solap = true; break; }
                                if (!solap) merged.add(new CellRangeAddress(start, grid.size() - 1, ci, ci));
                            }
                        }

                        for (CellRangeAddress mr : merged) sheet.addMergedRegion(mr);

                        for (int j = 0; j < numColumnas; j++) {
                            int maxLen = 0;
                            for (List<String> row : grid) if (j < row.size()) maxLen = Math.max(maxLen, row.get(j).length());
                            int ancho = Math.max(Math.min((int)(maxLen * 256 * 1.2f), 256 * 50), 256 * 10);
                            sheet.setColumnWidth(j, ancho);
                        }
                        for (int i = 0; i < grid.size(); i++) {
                            Row r = sheet.getRow(i);
                            if (r != null) r.setHeightInPoints(i == 0 ? 20f : 16f);
                        }

                        try (FileOutputStream fos = new FileOutputStream(outPath)) { wb.write(fos); }
                        System.out.println("  Pagina " + pagina + ": filas=" + grid.size() + " columnas=" + numColumnas + " merged=" + merged.size() + " -> " + outPath);
                    }
                }
            }
        }
    }
}
