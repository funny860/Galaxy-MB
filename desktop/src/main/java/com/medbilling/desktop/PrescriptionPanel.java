package com.medbilling.desktop;

import com.medbilling.core.billing.BillDraft;
import com.medbilling.core.billing.BillLine;
import com.medbilling.core.billing.Prescription;
import java.util.List;
import java.util.Map;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** Patient and doctor details the register needs for Schedule H1 and X items. */
public final class PrescriptionPanel extends VBox {
    private final TextField patientName = field("patientName", "Patient name");
    private final TextField patientAddress = field("patientAddress", "Patient address");
    private final TextField doctorName = field("doctorName", "Doctor name");
    private final TextField doctorAddress = field("doctorAddress", "Doctor or clinic address");
    private final VBox patientAddressBox;
    private final Label neededFor = new Label();
    private final Map<String, TextField> byName;
    private BillDraft draft;
    private boolean loading;

    public PrescriptionPanel() {
        setId("prescriptionPanel");
        getStyleClass().add("prescription-panel");
        setSpacing(8);

        Label heading = new Label("Prescription");
        heading.getStyleClass().add("semibold");
        heading.setMinWidth(Region.USE_PREF_SIZE);
        neededFor.getStyleClass().add("rx-tag");
        neededFor.setWrapText(true);   // a long list of medicines goes onto more lines
        HBox top = new HBox(8, heading, neededFor);
        top.setAlignment(Pos.CENTER_LEFT);

        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(6);
        ColumnConstraints half = new ColumnConstraints();
        half.setPercentWidth(50);
        half.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(half, half);
        grid.add(labelled("Patient", patientName), 0, 0);
        grid.add(labelled("Doctor", doctorName), 1, 0);
        patientAddressBox = labelled("Patient address", patientAddress);
        grid.add(patientAddressBox, 0, 1);
        grid.add(labelled("Doctor or clinic address", doctorAddress), 1, 1);

        getChildren().addAll(top, grid);
        byName = Map.of("patient name", patientName, "patient address", patientAddress, "doctor name", doctorName,
                "doctor address", doctorAddress);
        for (TextField f : byName.values()) {
            f.textProperty().addListener((obs, old, now) -> {
                if (!now.isBlank()) {
                    f.getStyleClass().remove("missing");
                }
                if (!loading && draft != null) {
                    draft.setPrescription(read());
                }
            });
        }
        setVisible(false);
        setManaged(false);
    }

    /** Shows the panel while the bill needs register details, filled from the bill. */
    public void showFor(BillDraft bill) {
        draft = bill;
        boolean needed = bill.needsRegisterDetails();
        setVisible(needed);
        setManaged(needed);
        loading = true;
        try {
            Prescription p = bill.prescription();
            setIfDifferent(patientName, p.patientName());
            setIfDifferent(patientAddress, p.patientAddress());
            setIfDifferent(doctorName, p.doctorName());
            setIfDifferent(doctorAddress, p.doctorAddress());
            if (!needed) {
                byName.values().forEach(f -> f.getStyleClass().remove("missing"));
                return;
            }
            List<BillLine> lines = bill.lines();
            boolean needsAddress = lines.stream().anyMatch(l -> l.schedule().needsPatientAddress());
            patientAddressBox.setVisible(needsAddress);
            patientAddressBox.setManaged(needsAddress);
            patientAddress.setVisible(needsAddress);
            lines.stream().filter(l -> l.schedule().needsRegister()).findFirst()
                    .ifPresent(l -> neededFor.setText("Needed for " + l.productName()));
        } finally {
            loading = false;
        }
        if (patientName.getText().isBlank() && !bill.customerName().isBlank()) {
            patientName.setText(bill.customerName());
        }
    }

    public Prescription read() {
        return new Prescription(patientName.getText().strip(), patientAddress.getText().strip(),
                doctorName.getText().strip(), doctorAddress.getText().strip());
    }

    /** Marks the named fields (as {@code missingPrescriptionFields} names them) and focuses the first. */
    public void markMissing(List<String> fields) {
        byName.forEach((name, field) -> {
            field.getStyleClass().remove("missing");
            if (fields.contains(name)) {
                field.getStyleClass().add("missing");
            }
        });
        if (!fields.isEmpty() && byName.containsKey(fields.get(0))) {
            byName.get(fields.get(0)).requestFocus();
        }
    }

    private static void setIfDifferent(TextField field, String text) {
        if (!field.getText().equals(text)) {
            field.setText(text);
        }
    }

    private static TextField field(String id, String accessible) {
        TextField f = new TextField();
        f.setId(id);
        f.setAccessibleText(accessible);
        return f;
    }

    private static VBox labelled(String text, TextField field) {
        Label label = new Label(text);
        label.getStyleClass().addAll("muted", "field-label");
        label.setLabelFor(field);
        label.setWrapText(true);
        return new VBox(2, label, field);
    }
}
