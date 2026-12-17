package com.medbilling.desktop;

import com.medbilling.core.money.Money;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;

/** An amount: the rupee sign in the text face and the digits in the mono face, so columns line up. */
public final class MoneyLabel extends HBox {
    private final Label sign = new Label();
    private final Label rupee = new Label("₹");
    private final Label digits = new Label();
    private boolean signed;
    private Money amount = Money.ZERO;

    public MoneyLabel() {
        getStyleClass().add("money");
        sign.getStyleClass().add("sign");
        rupee.getStyleClass().add("rupee");
        digits.getStyleClass().add("digits");
        for (Label part : new Label[] {sign, rupee, digits}) {
            part.setMinWidth(USE_PREF_SIZE);
        }
        getChildren().addAll(sign, rupee, digits);
        setAmount(Money.ZERO);
    }

    public void setAmount(Money amount) {
        this.amount = amount;
        long paise = amount.paise();
        String s = paise < 0 ? "\u2212" : signed && paise > 0 ? "+" : "";
        sign.setText(s);
        sign.setVisible(!s.isEmpty());
        sign.setManaged(!s.isEmpty());
        digits.setText(Money.ofPaise(Math.abs(paise)).toIndianString());
    }

    /** Shows {@code +} before positive amounts. */
    public void setSigned(boolean signed) {
        this.signed = signed;
        setAmount(amount);
    }

    public Money getAmount() {
        return amount;
    }

    public String getText() {
        return sign.getText() + rupee.getText() + digits.getText();
    }
}
