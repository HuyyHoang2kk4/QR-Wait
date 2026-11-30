package com.qrwait.qr.service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.Image;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.qrwait.common.exception.BusinessException;
import com.qrwait.common.exception.ErrorCode;
import com.qrwait.common.util.TokenGenerator;
import com.qrwait.display.service.WebSocketBroadcaster.WsBroadcastEvent;
import com.qrwait.iam.security.UserPrincipal;
import com.qrwait.queue.entity.Queue;
import com.qrwait.queue.repository.QueueRepository;
import com.qrwait.queue.service.QueueService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.text.Normalizer;
import java.util.Map;
import java.util.UUID;

/**
 * Module M4: Sinh Poster QR chuan in an PDF/PNG (ZXing + OpenPDF) & Doi ma QR moi (FR-012, FR-013, BRL-003).
 */
@Service
public class QrStudioService {

    public record QrRotateResponse(UUID queueId, String qrToken, String checkinUrl) {}

    private static final Map<String, Rectangle> PAPER_SIZES = Map.of(
            "A4", PageSize.A4,
            "A5", PageSize.A5,
            "DESK", new Rectangle(420f, 520f)
    );

    private final QueueRepository queueRepository;
    private final QueueService queueService;
    private final ApplicationEventPublisher eventPublisher;
    private final String frontendBaseUrl;

    public QrStudioService(
            QueueRepository queueRepository,
            QueueService queueService,
            ApplicationEventPublisher eventPublisher,
            @Value("${app.cors.allowed-origins:http://localhost:5173}") String allowedOrigins) {
        this.queueRepository = queueRepository;
        this.queueService = queueService;
        this.eventPublisher = eventPublisher;
        String firstOrigin = allowedOrigins.split(",")[0].trim();
        this.frontendBaseUrl = firstOrigin.endsWith("/")
                ? firstOrigin.substring(0, firstOrigin.length() - 1)
                : firstOrigin;
    }

    @Transactional
    public QrRotateResponse rotateQrToken(UserPrincipal actor, UUID queueId) {
        Queue queue = queueService.requireQueueWithAccess(actor, queueId);
        String newToken = TokenGenerator.nextHexToken(16);
        queue.setQrToken(newToken);
        queueRepository.save(queue);

        eventPublisher.publishEvent(new WsBroadcastEvent(
                "/topic/branch/" + queue.getBranch().getId() + "/tv",
                Map.of(
                        "type", "TV_QR_ROTATED",
                        "qrQueueId", queue.getId().toString(),
                        "qrToken", newToken
                )
        ));
        return new QrRotateResponse(queue.getId(), newToken, buildCheckinUrl(newToken));
    }

    @Transactional(readOnly = true)
    public byte[] generatePoster(UserPrincipal actor, UUID queueId, String format, String paperSize, String accentColor) {
        Queue queue = queueService.requireQueueWithAccess(actor, queueId);
        String checkinUrl = buildCheckinUrl(queue.getQrToken());

        if ("png".equalsIgnoreCase(format)) {
            return generateQrPng(checkinUrl, 900);
        }
        if (!"pdf".equalsIgnoreCase(format)) {
            throw new BusinessException(ErrorCode.ERR_INVALID_INPUT,
                    "Dinh dang poster khong hop le (chi ho tro pdf hoac png).");
        }

        Rectangle pageRect = PAPER_SIZES.get(paperSize == null ? "A4" : paperSize.trim().toUpperCase());
        if (pageRect == null) {
            throw new BusinessException(ErrorCode.ERR_INVALID_INPUT,
                    "Kho giay khong hop le (chi ho tro A4, A5 hoac DESK).");
        }

        Color accent = parseHexColor(accentColor);
        byte[] qrPng = generateQrPng(checkinUrl, 750);

        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            Document doc = new Document(pageRect, 36, 36, 36, 36);
            PdfWriter.getInstance(doc, baos);
            doc.open();

            PdfPTable banner = new PdfPTable(1);
            banner.setWidthPercentage(100);
            Font brandFont = new Font(Font.HELVETICA, 18, Font.BOLD, Color.WHITE);
            PdfPCell headerCell = new PdfPCell(new Paragraph(
                    toAsciiSafe(queue.getBranch().getOrganization().getName()), brandFont));
            headerCell.setBackgroundColor(accent);
            headerCell.setBorder(Rectangle.NO_BORDER);
            headerCell.setPadding(16);
            headerCell.setHorizontalAlignment(Element.ALIGN_CENTER);
            banner.addCell(headerCell);
            doc.add(banner);

            Font branchFont = new Font(Font.HELVETICA, 13, Font.BOLD, Color.DARK_GRAY);
            Paragraph branchPara = new Paragraph(toAsciiSafe(queue.getBranch().getName()), branchFont);
            branchPara.setAlignment(Element.ALIGN_CENTER);
            branchPara.setSpacingBefore(18);
            doc.add(branchPara);

            Font queueFont = new Font(Font.HELVETICA, 22, Font.BOLD, accent);
            Paragraph queuePara = new Paragraph(
                    toAsciiSafe(queue.getName()) + " (" + queue.getPrefix() + ")", queueFont);
            queuePara.setAlignment(Element.ALIGN_CENTER);
            queuePara.setSpacingBefore(8);
            queuePara.setSpacingAfter(16);
            doc.add(queuePara);

            Image qrImage = Image.getInstance(qrPng);
            float qrTargetSize = "A4".equalsIgnoreCase(paperSize) ? 280f : 210f;
            qrImage.scaleToFit(qrTargetSize, qrTargetSize);
            qrImage.setAlignment(Element.ALIGN_CENTER);
            doc.add(qrImage);

            Font guideFont = new Font(Font.HELVETICA, 12, Font.NORMAL, Color.BLACK);
            Paragraph guide = new Paragraph("QUET MA QR DE LAY SO THU TU TU DONG", guideFont);
            guide.setAlignment(Element.ALIGN_CENTER);
            guide.setSpacingBefore(16);
            doc.add(guide);

            Font urlFont = new Font(Font.COURIER, 9, Font.NORMAL, Color.GRAY);
            Paragraph urlPara = new Paragraph(checkinUrl, urlFont);
            urlPara.setAlignment(Element.ALIGN_CENTER);
            urlPara.setSpacingBefore(10);
            doc.add(urlPara);

            doc.close();
            return baos.toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("Khong the tao file PDF poster QR.", ex);
        }
    }

    private byte[] generateQrPng(String content, int sizePx) {
        try {
            QRCodeWriter writer = new QRCodeWriter();
            Map<EncodeHintType, Object> hints = Map.of(
                    EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M,
                    EncodeHintType.MARGIN, 2
            );
            BitMatrix matrix = writer.encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(matrix, "PNG", out);
            return out.toByteArray();
        } catch (WriterException | IOException ex) {
            throw new IllegalStateException("Khong the sinh hinh anh ma QR.", ex);
        }
    }

    private String buildCheckinUrl(String qrToken) {
        return frontendBaseUrl + "/c/" + qrToken;
    }

    private static Color parseHexColor(String hex) {
        if (hex != null && hex.matches("^#[0-9A-Fa-f]{6}$")) {
            return Color.decode(hex);
        }
        return new Color(0x4F, 0x46, 0xE5);
    }

    private static String toAsciiSafe(String value) {
        if (value == null) {
            return "";
        }
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .replace('\u0111', 'd')
                .replace('\u0110', 'D');
        return normalized.replaceAll("[^\\x20-\\x7E]", "");
    }
}
