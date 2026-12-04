package com.pantrypilot.ai.internal.receipt;

import com.pantrypilot.ai.internal.AiProcessingException;
import com.pantrypilot.ai.internal.AiProperties;
import com.pantrypilot.ai.internal.DetectedLine;
import com.pantrypilot.ai.internal.ProposalBuilder;
import com.pantrypilot.ai.internal.ProposalResult;
import com.pantrypilot.ai.internal.llm.LlmException;
import com.pantrypilot.ai.internal.ocr.ImageInput;
import com.pantrypilot.ai.internal.ocr.OcrEngine;
import com.pantrypilot.ai.internal.ocr.OcrException;
import com.pantrypilot.ai.internal.ocr.ReceiptImagePreprocessor;
import com.pantrypilot.ai.internal.units.Measured;
import com.pantrypilot.ai.internal.units.UnitNormalizer;
import com.pantrypilot.shared.Direction;
import com.pantrypilot.shared.Source;
import com.pantrypilot.shared.Unit;
import java.awt.image.BufferedImage;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Receipt scanning: clean the image, OCR it, parse the lines, and propose
 * adding the items to the inventory with the real prices that were paid.
 */
@Service
public class ReceiptService {

    private static final Logger log = LoggerFactory.getLogger(ReceiptService.class);
    private static final int MAX_OCR_CHARS_IN_RESULT = 4000;
    // OCR reads the letter O of "8OZ" as a zero; no receipt unit is spelled "0Z", so it is safe to undo.
    private static final Pattern ZERO_FOR_OUNCE = Pattern.compile("(?i)(\\d)\\s?0Z\\b");
    // "BANANAS 6CT" or "EGGS 12PK": one line on the receipt, several items in the pack.
    private static final Pattern PACK_SIZE = Pattern.compile("(?i)\\b(\\d{1,3})\\s?(?:ct|pk|pack|count)\\b");
    private static final Pattern DOZEN = Pattern.compile("(?i)\\b(?:doz|dozen|dz)\\b");
    private static final java.util.Set<String> DOZEN_WORDS = java.util.Set.of("doz", "dozen", "dozens", "dz");
    private static final BigDecimal DOZEN_SIZE = BigDecimal.valueOf(12);

    private final OcrEngine ocr;
    private final LlmReceiptParser llmParser;
    private final ProposalBuilder proposals;
    private final boolean binarize;

    public ReceiptService(
            OcrEngine ocr, LlmReceiptParser llmParser, ProposalBuilder proposals, AiProperties properties) {
        this.ocr = ocr;
        this.llmParser = llmParser;
        this.proposals = proposals;
        this.binarize = properties.ocr().binarize();
    }

    public ProposalResult process(byte[] imageBytes, long householdId, long userId) {
        BufferedImage image = ReceiptImagePreprocessor.prepare(ImageInput.decode(imageBytes), binarize);
        String text;
        try {
            text = ocr.read(image);
        } catch (OcrException e) {
            throw new AiProcessingException("Receipt scanning is not available on this server", e);
        }
        if (text.isBlank()) {
            throw new AiProcessingException("No text could be read from that photo");
        }
        return fromText(text, householdId, userId);
    }

    /** Parses already-recognised receipt text. Separate from {@link #process} so it can be tested without OCR. */
    public ProposalResult fromText(String rawOcrText, long householdId, long userId) {
        String ocrText = ZERO_FOR_OUNCE.matcher(rawOcrText).replaceAll("$1OZ");
        List<String> warnings = new ArrayList<>();
        ParsedReceipt receipt;
        String parser = "model";
        try {
            receipt = llmParser.parse(ocrText);
        } catch (LlmException e) {
            log.warn("Receipt model parsing failed, using the layout parser instead: {}", e.getMessage());
            receipt = HeuristicReceiptParser.parse(ocrText);
            parser = "layout";
            warnings.add("The language model was unavailable, so item names were not expanded. Please check each line.");
        }

        List<DetectedLine> detected = new ArrayList<>();
        for (ReceiptLine line : receipt.lines()) {
            Measured measured = measure(line.quantity(), line.unitWord());
            measured = withPackSize(line.rawText(), measured);
            if (measured.quantity().signum() <= 0) {
                continue;
            }
            detected.add(new DetectedLine(
                    line.rawText(),
                    line.name(),
                    measured.quantity(),
                    measured.unit(),
                    unitPrice(line.lineTotal(), measured.quantity()),
                    line.confidence(),
                    line.lineTotal() == null ? null : "Line total " + line.lineTotal().setScale(2, RoundingMode.HALF_UP)));
        }

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("parser", parser);
        if (receipt.store() != null) {
            meta.put("store", receipt.store());
        }
        if (receipt.purchaseDate() != null) {
            meta.put("purchaseDate", receipt.purchaseDate());
        }
        meta.put("ocrText", ocrText.length() > MAX_OCR_CHARS_IN_RESULT
                ? ocrText.substring(0, MAX_OCR_CHARS_IN_RESULT)
                : ocrText);
        return proposals.build(
                householdId, userId, Source.RECEIPT, Direction.IN, null, null, detected, warnings, meta);
    }

    /**
     * Converts the model's quantity and unit word to a base unit. For "EGGS LARGE DOZ" some models
     * answer {@code quantity 12, unit "dozen"}: they have already counted the eggs, and multiplying
     * by 12 again would give 144. A whole number of dozens on one receipt line (12, 24, ...) is
     * therefore taken as the count itself; 1 or 2 dozen still becomes 12 or 24.
     */
    static Measured measure(BigDecimal quantity, String unitWord) {
        if (quantity != null && unitWord != null
                && DOZEN_WORDS.contains(unitWord.toLowerCase(java.util.Locale.ROOT).replaceAll("[.\\s]", ""))
                && quantity.compareTo(DOZEN_SIZE) >= 0
                && quantity.remainder(DOZEN_SIZE).signum() == 0) {
            return new Measured(quantity.stripTrailingZeros().setScale(0), Unit.COUNT);
        }
        return UnitNormalizer.normalize(quantity, unitWord).orElse(new Measured(quantity, Unit.COUNT));
    }

    /**
     * The model often reads "EGGS 12CT" as one item. When it reports a single item and the line
     * names a pack size, the pack size is the real count, so the unit price is per egg, not per carton.
     */
    static Measured withPackSize(String rawText, Measured measured) {
        if (measured.unit() != Unit.COUNT || measured.quantity().compareTo(BigDecimal.ONE) != 0 || rawText == null) {
            return measured;
        }
        Matcher pack = PACK_SIZE.matcher(rawText);
        if (pack.find()) {
            int size = Integer.parseInt(pack.group(1));
            return size > 1 ? new Measured(BigDecimal.valueOf(size), Unit.COUNT) : measured;
        }
        return DOZEN.matcher(rawText).find() ? new Measured(BigDecimal.valueOf(12), Unit.COUNT) : measured;
    }

    /** Price of one base unit, computed here rather than trusted from the model's arithmetic. */
    static BigDecimal unitPrice(BigDecimal lineTotal, BigDecimal quantity) {
        if (lineTotal == null || quantity.signum() <= 0) {
            return null;
        }
        return lineTotal.divide(quantity, 6, RoundingMode.HALF_UP).stripTrailingZeros();
    }
}
