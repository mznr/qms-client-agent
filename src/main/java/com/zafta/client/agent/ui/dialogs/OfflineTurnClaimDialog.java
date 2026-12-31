package com.zafta.client.agent.ui.dialogs;

import com.zafta.client.agent.models.online.CounterOfflineTurnRequest;
import com.zafta.client.agent.models.online.CounterOfflineTurnRequest.ActionMode;
import com.zafta.client.agent.models.online.CounterOfflineTurnResult;
import com.zafta.client.agent.models.online.OnlineServiceOption;
import com.zafta.client.agent.models.online.OnlineTurnLookupItem;
import com.zafta.client.agent.services.QMSAgentService;
import com.zafta.client.agent.ui.AppFonts;
import com.zafta.client.agent.ui.theme.AppTheme;
import com.zafta.client.agent.ui.theme.DialogChrome;
import com.zafta.client.agent.ui.theme.VectorIcons;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Counter dialog for verifying and servicing reserved online turns via typed TK tracking code
 * or national ID when central sync or ticket printing is unavailable, plus completing active turns.
 */
public class OfflineTurnClaimDialog extends JDialog {

    private final QMSAgentService agentService;

    private final JTextField searchField = new JTextField(18);
    private final JButton searchBtn = new JButton("جستجو");
    private final DefaultTableModel tableModel;
    private final JTable resultsTable;

    private final JTextField turnRefField = new JTextField(16);
    private final JTextField nationalIdField = new JTextField(14);
    private final JLabel serviceLabel = createRightLabel("انتخاب خدمت نوبت (مطابق پیامک مشتری):");
    private final JComboBox<ServiceChoice> serviceCombo = new JComboBox<>();

    private final JButton startServingBtn = new JButton("شروع خدمت (ثبت مستقیم)");
    private final JButton markCompletedBtn = new JButton("ثبت پایان خدمت");
    private final JButton issueNumberBtn = new JButton("صدور شماره صف");
    private final JButton completeCurrentBtn = new JButton("پایان خدمت جاری باجه");
    private final JButton closeBtn = new JButton("بستن");

    private final JTextArea feedbackLabel = createFeedbackArea();
    private final List<OnlineTurnLookupItem> loadedItems = new ArrayList<>();
    private final List<OnlineServiceOption> availableServices = new ArrayList<>();
    private boolean matchedCachedTurn = false;
    private boolean serviceSelectorVisible = false;
    private boolean busy = false;
    private boolean suppressFieldReset = false;

    public OfflineTurnClaimDialog(JFrame parent, QMSAgentService agentService) {
        super(parent, "مدیریت نوبت اینترنتی / کد پیگیری (TK)", true);
        this.agentService = agentService;

        String[] columns = {"کد پیگیری", "کد ملی", "خدمت", "ساعت", "شماره", "وضعیت"};
        this.tableModel = new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        this.resultsTable = new JTable(tableModel);

        initUI();
        bindInputValidationListeners();
        refreshActionButtonsState();
        loadServicesAsync();
    }

    private void initUI() {
        applyComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
        setResizable(true);

        JPanel main = new JPanel(new BorderLayout());
        main.setBackground(AppTheme.bg());
        main.add(DialogChrome.createGradientBanner(
                "پذیرش و ثبت نوبت با کد پیگیری (TK)",
                "اعتبارسنجی آفلاین رمزنگاری‌شده یا جستجو در نوبت‌های امروز بدون نیاز به اتصال سرور مرکزی",
                VectorIcons.lock(20, Color.WHITE)
        ), BorderLayout.NORTH);

        JPanel body = new JPanel(new BorderLayout(0, 10));
        body.setBackground(AppTheme.bg());
        body.setBorder(BorderFactory.createEmptyBorder(12, 16, 12, 16));

        body.add(buildSearchCard(), BorderLayout.NORTH);
        body.add(buildActionFormCard(), BorderLayout.CENTER);
        body.add(buildFooter(), BorderLayout.SOUTH);

        main.add(body, BorderLayout.CENTER);
        setContentPane(main);

        pack();
        setMinimumSize(new Dimension(740, 590));
        setSize(790, 640);
        setLocationRelativeTo(getOwner());
    }

    private static JTextArea createFeedbackArea() {
        JTextArea area = new JTextArea(" ");
        area.setEditable(false);
        area.setFocusable(false);
        area.setOpaque(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setRows(2);
        area.setComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
        area.setFont(AppFonts.PERSIAN_BOLD.deriveFont(12f));
        area.setForeground(AppTheme.textMuted());
        area.setMargin(new Insets(4, 6, 8, 6));
        return area;
    }

    private JPanel buildSearchCard() {
        JPanel card = createCardPanel();
        card.setLayout(new BorderLayout(0, 8));

        JPanel topRow = new JPanel(new BorderLayout(8, 0));
        topRow.setOpaque(false);

        JLabel title = new JLabel("جستجو در نوبت‌های کش‌شده امروز شعبه (با کد TK یا کد ملی):", SwingConstants.RIGHT);
        title.setFont(AppFonts.PERSIAN_BOLD.deriveFont(12.5f));
        title.setForeground(AppTheme.text());
        topRow.add(title, BorderLayout.NORTH);

        JPanel queryBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        queryBar.setOpaque(false);
        searchField.setFont(AppFonts.PERSIAN.deriveFont(13f));
        searchField.setToolTipText("مثال: TK-7F9A2C-8H3 یا 0010017712");
        searchField.addActionListener(e -> performSearch());

        searchBtn.setFont(AppFonts.PERSIAN_BOLD.deriveFont(12f));
        searchBtn.setBackground(AppTheme.primary());
        searchBtn.setForeground(Color.WHITE);
        searchBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        searchBtn.addActionListener(e -> performSearch());

        queryBar.add(searchBtn);
        queryBar.add(searchField);
        topRow.add(queryBar, BorderLayout.CENTER);
        card.add(topRow, BorderLayout.NORTH);

        resultsTable.setFont(AppFonts.PERSIAN.deriveFont(12f));
        resultsTable.getTableHeader().setFont(AppFonts.PERSIAN_BOLD.deriveFont(11.5f));
        resultsTable.setRowHeight(26);
        resultsTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        resultsTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                int row = resultsTable.getSelectedRow();
                if (row >= 0 && row < loadedItems.size()) {
                    applySelectedLookupItem(loadedItems.get(row));
                }
            }
        });

        JScrollPane tableScroll = new JScrollPane(resultsTable);
        tableScroll.setPreferredSize(new Dimension(680, 125));
        card.add(tableScroll, BorderLayout.CENTER);
        return card;
    }

    private JPanel buildActionFormCard() {
        JPanel card = createCardPanel();
        card.setLayout(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(6, 6, 6, 6);

        JLabel sectionTitle = new JLabel("مشخصات نوبت و عملیات باجه:", SwingConstants.RIGHT);
        sectionTitle.setFont(AppFonts.PERSIAN_BOLD.deriveFont(13f));
        sectionTitle.setForeground(AppTheme.text());
        c.gridx = 0;
        c.gridy = 0;
        c.gridwidth = 2;
        c.weightx = 1.0;
        card.add(sectionTitle, c);

        c.gridwidth = 1;
        c.gridy = 1;
        c.gridx = 1;
        c.weightx = 0.0;
        card.add(createRightLabel("کد پیگیری (TK-XXXXXX-YYY):"), c);
        c.gridx = 0;
        c.weightx = 1.0;
        turnRefField.setFont(AppFonts.PERSIAN_BOLD.deriveFont(13f));
        card.add(turnRefField, c);

        c.gridy = 2;
        c.gridx = 1;
        c.weightx = 0.0;
        card.add(createRightLabel("کد ملی مشتری (۱۰ رقمی، الزامی برای تأیید آفلاین):"), c);
        c.gridx = 0;
        c.weightx = 1.0;
        nationalIdField.setFont(AppFonts.PERSIAN.deriveFont(13f));
        nationalIdField.setToolTipText("فقط ۱۰ رقم کد ملی معتبر مجاز است");
        ((AbstractDocument) nationalIdField.getDocument()).setDocumentFilter(new NationalIdDigitsDocumentFilter());
        card.add(nationalIdField, c);

        c.gridy = 3;
        c.gridx = 1;
        c.weightx = 0.0;
        card.add(serviceLabel, c);
        c.gridx = 0;
        c.weightx = 1.0;
        serviceCombo.setFont(AppFonts.PERSIAN.deriveFont(12.5f));
        card.add(serviceCombo, c);
        setServiceSelectorVisible(false);

        JPanel actionRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        actionRow.setOpaque(false);

        styleActionButton(startServingBtn, AppTheme.primary(), Color.WHITE);
        styleActionButton(issueNumberBtn, AppTheme.WARNING, AppTheme.MIDNIGHT);
        styleActionButton(markCompletedBtn, AppTheme.SUCCESS, Color.WHITE);

        startServingBtn.addActionListener(e -> submitAction(ActionMode.START_SERVING));
        issueNumberBtn.addActionListener(e -> submitAction(ActionMode.ISSUE_QUEUE_NUMBER));
        markCompletedBtn.addActionListener(e -> submitAction(ActionMode.MARK_COMPLETED));

        actionRow.add(markCompletedBtn);
        actionRow.add(issueNumberBtn);
        actionRow.add(startServingBtn);

        c.gridy = 4;
        c.gridx = 0;
        c.gridwidth = 2;
        card.add(actionRow, c);

        JPanel feedbackBox = new JPanel(new BorderLayout());
        feedbackBox.setBackground(AppTheme.elevated());
        feedbackBox.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(AppTheme.border()),
                BorderFactory.createEmptyBorder(4, 8, 6, 8)
        ));
        feedbackBox.setMinimumSize(new Dimension(400, 54));
        feedbackBox.add(feedbackLabel, BorderLayout.CENTER);

        c.gridy = 5;
        c.fill = GridBagConstraints.BOTH;
        c.weighty = 0.25;
        c.insets = new Insets(6, 6, 8, 6);
        card.add(feedbackBox, c);

        return card;
    }

    private JPanel buildFooter() {
        JPanel footer = new JPanel(new BorderLayout(8, 0));
        footer.setOpaque(false);

        styleActionButton(completeCurrentBtn, AppTheme.elevated(), AppTheme.text());
        completeCurrentBtn.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(AppTheme.border()),
                BorderFactory.createEmptyBorder(6, 12, 6, 12)
        ));
        completeCurrentBtn.addActionListener(e -> completeCurrentTurn());

        closeBtn.setFont(AppFonts.PERSIAN.deriveFont(12f));
        closeBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        closeBtn.addActionListener(e -> dispose());

        footer.add(closeBtn, BorderLayout.WEST);
        footer.add(completeCurrentBtn, BorderLayout.EAST);
        return footer;
    }

    private JPanel createCardPanel() {
        JPanel panel = new JPanel();
        panel.setBackground(AppTheme.surface());
        panel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(AppTheme.border()),
                BorderFactory.createEmptyBorder(10, 12, 10, 12)
        ));
        return panel;
    }

    private JLabel createRightLabel(String text) {
        JLabel label = new JLabel(text, SwingConstants.RIGHT);
        label.setFont(AppFonts.PERSIAN.deriveFont(12.5f));
        label.setForeground(AppTheme.text());
        return label;
    }

    private void styleActionButton(JButton button, Color bg, Color fg) {
        button.setFont(AppFonts.PERSIAN_BOLD.deriveFont(12f));
        button.setBackground(bg);
        button.setForeground(fg);
        button.setMargin(new Insets(6, 14, 6, 14));
        button.setFocusPainted(false);
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
    }

    private void setServiceSelectorVisible(boolean visible) {
        this.serviceSelectorVisible = visible;
        serviceLabel.setVisible(visible);
        serviceCombo.setVisible(visible);
        refreshActionButtonsState();
        if (getContentPane() != null) {
            getContentPane().revalidate();
            getContentPane().repaint();
        }
    }

    private void applySelectedLookupItem(OnlineTurnLookupItem item) {
        if (item == null) {
            return;
        }
        suppressFieldReset = true;
        try {
            matchedCachedTurn = true;
            setServiceSelectorVisible(false);
            if (item.getTurnRefCode() != null) {
                turnRefField.setText(item.getTurnRefCode());
            }
            if (item.getNationalId() != null) {
                nationalIdField.setText(QMSAgentService.normalizeCounterInput(item.getNationalId()));
            }
            if (item.getServiceId() != null) {
                for (int i = 0; i < serviceCombo.getItemCount(); i++) {
                    ServiceChoice choice = serviceCombo.getItemAt(i);
                    if (choice != null && item.getServiceId().equals(choice.id())) {
                        serviceCombo.setSelectedIndex(i);
                        break;
                    }
                }
            }
        } finally {
            suppressFieldReset = false;
        }
        refreshActionButtonsState();
    }

    private void loadServicesAsync() {
        SwingWorker<List<OnlineServiceOption>, Void> worker = new SwingWorker<>() {
            @Override
            protected List<OnlineServiceOption> doInBackground() {
                return agentService.listOnlineServices();
            }

            @Override
            protected void done() {
                try {
                    List<OnlineServiceOption> services = get();
                    availableServices.clear();
                    serviceCombo.removeAllItems();
                    if (services != null && !services.isEmpty()) {
                        availableServices.addAll(services);
                        if (services.size() > 1) {
                            serviceCombo.addItem(new ServiceChoice(null, "لطفاً خدمت نوبت را انتخاب کنید..."));
                        }
                        for (OnlineServiceOption opt : services) {
                            String sid = opt.getId() != null && !opt.getId().isBlank() ? opt.getId() : opt.getServiceId();
                            String label = opt.getTitle() != null ? opt.getTitle() : sid;
                            if (!opt.isAssignedToCounter()) {
                                label = label + " (سایر باجه‌ها)";
                            }
                            serviceCombo.addItem(new ServiceChoice(sid, label));
                        }
                    } else {
                        serviceCombo.addItem(new ServiceChoice(null, "هیچ خدمت آنلاینی در شعبه یافت نشد"));
                    }
                    refreshActionButtonsState();
                } catch (Exception ignored) {
                }
            }
        };
        worker.execute();
    }

    private void performSearch() {
        String query = QMSAgentService.normalizeCounterInput(searchField.getText());
        if (query.isBlank()) {
            setFeedback("لطفاً کد پیگیری یا کد ملی را وارد کنید.", AppTheme.WARNING);
            return;
        }
        setBusy(true);
        setFeedback("در حال جستجو...", AppTheme.textMuted());

        SwingWorker<List<OnlineTurnLookupItem>, Void> worker = new SwingWorker<>() {
            @Override
            protected List<OnlineTurnLookupItem> doInBackground() {
                return agentService.lookupOnlineTurns(query);
            }

            @Override
            protected void done() {
                setBusy(false);
                try {
                    List<OnlineTurnLookupItem> items = get();
                    loadedItems.clear();
                    tableModel.setRowCount(0);
                    if (items == null || items.isEmpty()) {
                        matchedCachedTurn = false;
                        setFeedback("نوبتی در حافظه امروز شعبه یافت نشد؛ کد پیگیری ۹ کاراکتری (TK-...) و کد ملی معتبر مشتری را وارد کنید.", AppTheme.WARNING);
                        suppressFieldReset = true;
                        try {
                            if (query.toUpperCase().startsWith("TK-")) {
                                turnRefField.setText(query.toUpperCase());
                            } else if (query.matches("\\d{10}")) {
                                nationalIdField.setText(query);
                            }
                        } finally {
                            suppressFieldReset = false;
                        }
                        refreshActionButtonsState();
                        return;
                    }
                    loadedItems.addAll(items);
                    for (OnlineTurnLookupItem item : items) {
                        tableModel.addRow(new Object[]{
                                item.getTurnRefCode() != null ? item.getTurnRefCode() : "-",
                                item.getNationalId() != null ? item.getNationalId() : "-",
                                item.getServiceTitle() != null ? item.getServiceTitle() : "-",
                                item.getTime() != null ? item.getTime().toString() : "-",
                                item.getInvocationNumber() > 0 ? item.getInvocationNumber() : "-",
                                item.getStatus() != null ? item.getStatus() : "-"
                        });
                    }
                    if (!items.isEmpty()) {
                        resultsTable.setRowSelectionInterval(0, 0);
                        applySelectedLookupItem(items.get(0));
                    }
                    setFeedback("تعداد " + items.size() + " نوبت یافت شد.", AppTheme.SUCCESS);
                } catch (Exception ex) {
                    setFeedback("خطا در جستجو: " + ex.getMessage(), AppTheme.DANGER);
                }
            }
        };
        worker.execute();
    }

    private void submitAction(ActionMode mode) {
        String refCode = QMSAgentService.normalizeCounterInput(turnRefField.getText()).toUpperCase();
        String nationalId = QMSAgentService.normalizeCounterInput(nationalIdField.getText()).replaceAll("[\\s-]+", "");
        ServiceChoice selectedService = (ServiceChoice) serviceCombo.getSelectedItem();

        if (refCode.isBlank() && nationalId.isBlank()) {
            setFeedback("کد پیگیری (TK) یا کد ملی را وارد نمایید.", AppTheme.WARNING);
            return;
        }
        if (!nationalId.isBlank() && !QMSAgentService.isValidIranianNationalId(nationalId)) {
            setFeedback("کد ملی واردشده معتبر نیست؛ کد ملی باید ۱۰ رقمی و دارای رقم کنترل صحیح باشد.", AppTheme.DANGER);
            nationalIdField.requestFocusInWindow();
            return;
        }

        boolean matchesAnyLoaded = loadedItems.stream().anyMatch(item ->
                (item.getTurnRefCode() != null && item.getTurnRefCode().equalsIgnoreCase(refCode))
                        || (item.getTurnId() != null && item.getTurnId().equalsIgnoreCase(refCode))
        );
        if (!matchesAnyLoaded) {
            matchedCachedTurn = false;
        }

        if (!matchedCachedTurn && nationalId.isBlank()) {
            setFeedback("برای ثبت نوبت همگام‌سازی‌نشده، وارد کردن کد ملی ۱۰ رقمی مشتری الزامی است.", AppTheme.WARNING);
            nationalIdField.requestFocusInWindow();
            return;
        }

        String selectedServiceId = selectedService != null ? selectedService.id() : null;
        if (matchedCachedTurn) {
            selectedServiceId = loadedItems.stream()
                    .filter(item -> item.getTurnRefCode() != null && item.getTurnRefCode().equalsIgnoreCase(refCode))
                    .map(OnlineTurnLookupItem::getServiceId)
                    .filter(id -> id != null && !id.isBlank())
                    .findFirst()
                    .orElse(selectedServiceId);
        } else if (mode == ActionMode.ISSUE_QUEUE_NUMBER && (selectedServiceId == null || selectedServiceId.isBlank())) {
            if (!serviceSelectorVisible) {
                setServiceSelectorVisible(true);
            }
            setFeedback("نوبت در حافظه شعبه نیست؛ لطفاً خدمت درج‌شده در پیامک مشتری را انتخاب و مجدداً دکمه صدور شماره صف را بزنید.", AppTheme.WARNING);
            serviceCombo.requestFocusInWindow();
            return;
        }

        CounterOfflineTurnRequest request = CounterOfflineTurnRequest.builder()
                .counterId(agentService.getCounterId())
                .turnRefCode(refCode.isBlank() ? null : refCode)
                .nationalId(nationalId.isBlank() ? null : nationalId)
                .serviceId(selectedServiceId)
                .mode(mode)
                .build();

        setBusy(true);
        setFeedback("در حال ارسال درخواست به سرور شعبه...", AppTheme.textMuted());

        SwingWorker<CounterOfflineTurnResult, Void> worker = new SwingWorker<>() {
            @Override
            protected CounterOfflineTurnResult doInBackground() {
                return agentService.submitOfflineTurnAction(request);
            }

            @Override
            protected void done() {
                setBusy(false);
                try {
                    CounterOfflineTurnResult result = get();
                    String numText = result.getInvocationNumber() > 0
                            ? " | شماره نوبت: " + result.getInvocationNumber()
                            : "";
                    String syncText = result.isQueuedForCentralSync()
                            ? " (در صف همگام‌سازی مرکزی ثبت شد)"
                            : "";
                    String msg = (result.getMessage() != null ? result.getMessage() : "عملیات انجام شد")
                            + numText + syncText;
                    setFeedback(msg, result.isServiceHandledByThisCounter() ? AppTheme.SUCCESS : AppTheme.WARNING);
                    DialogUtils.info(OfflineTurnClaimDialog.this, msg);
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    setFeedback("خطا: " + cause.getMessage(), AppTheme.DANGER);
                    DialogUtils.error(OfflineTurnClaimDialog.this, cause.getMessage());
                }
            }
        };
        worker.execute();
    }

    private void completeCurrentTurn() {
        setBusy(true);
        setFeedback("در حال ثبت پایان خدمت جاری باجه...", AppTheme.textMuted());

        SwingWorker<Boolean, Void> worker = new SwingWorker<>() {
            @Override
            protected Boolean doInBackground() {
                return agentService.completeCurrentTurn();
            }

            @Override
            protected void done() {
                setBusy(false);
                try {
                    boolean done = Boolean.TRUE.equals(get());
                    if (done) {
                        setFeedback("نوبت جاری باجه با موفقیت تکمیل شد.", AppTheme.SUCCESS);
                    } else {
                        setFeedback("نوبت اینترنتی فعالی برای این باجه یافت نشد.", AppTheme.WARNING);
                    }
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    setFeedback("خطا در تکمیل نوبت جاری: " + cause.getMessage(), AppTheme.DANGER);
                }
            }
        };
        worker.execute();
    }

    private void bindInputValidationListeners() {
        DocumentListener searchListener = new DocumentListener() {
            private void onChange() {
                refreshActionButtonsState();
            }

            @Override
            public void insertUpdate(DocumentEvent e) {
                onChange();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                onChange();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                onChange();
            }
        };
        searchField.getDocument().addDocumentListener(searchListener);

        DocumentListener turnInputsListener = new DocumentListener() {
            private void onChange() {
                if (!suppressFieldReset) {
                    matchedCachedTurn = isCurrentInputMatchingLoadedTurn();
                    String normNid = QMSAgentService.normalizeCounterInput(nationalIdField.getText()).replaceAll("[\\s-]+", "");
                    if (normNid.length() == 10 && !QMSAgentService.isValidIranianNationalId(normNid)) {
                        setFeedback("کد ملی واردشده معتبر نیست؛ کد ملی باید ۱۰ رقمی و دارای رقم کنترل صحیح باشد.", AppTheme.DANGER);
                    }
                }
                refreshActionButtonsState();
            }

            @Override
            public void insertUpdate(DocumentEvent e) {
                onChange();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                onChange();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                onChange();
            }
        };
        turnRefField.getDocument().addDocumentListener(turnInputsListener);
        nationalIdField.getDocument().addDocumentListener(turnInputsListener);
        serviceCombo.addActionListener(e -> refreshActionButtonsState());
    }

    private boolean isCurrentInputMatchingLoadedTurn() {
        String refCode = QMSAgentService.normalizeCounterInput(turnRefField.getText());
        if (refCode.isBlank()) {
            return false;
        }
        return loadedItems.stream().anyMatch(item ->
                (item.getTurnRefCode() != null && item.getTurnRefCode().equalsIgnoreCase(refCode))
                        || (item.getTurnId() != null && item.getTurnId().equalsIgnoreCase(refCode))
        );
    }

    private void refreshActionButtonsState() {
        ServiceChoice selectedService = (ServiceChoice) serviceCombo.getSelectedItem();
        ButtonState state = computeButtonState(
                busy,
                searchField.getText(),
                turnRefField.getText(),
                nationalIdField.getText(),
                matchedCachedTurn,
                serviceSelectorVisible,
                selectedService != null ? selectedService.id() : null
        );
        searchBtn.setEnabled(state.searchEnabled());
        startServingBtn.setEnabled(state.startServingEnabled());
        issueNumberBtn.setEnabled(state.issueNumberEnabled());
        markCompletedBtn.setEnabled(state.markCompletedEnabled());
        completeCurrentBtn.setEnabled(state.completeCurrentEnabled());
    }

    public record ButtonState(
            boolean searchEnabled,
            boolean startServingEnabled,
            boolean issueNumberEnabled,
            boolean markCompletedEnabled,
            boolean completeCurrentEnabled
    ) {
    }

    public static ButtonState computeButtonState(
            boolean busy,
            String searchText,
            String turnRefText,
            String nationalIdText,
            boolean matchedCachedTurn,
            boolean serviceSelectorVisible,
            String selectedServiceId
    ) {
        if (busy) {
            return new ButtonState(false, false, false, false, false);
        }
        String normSearch = QMSAgentService.normalizeCounterInput(searchText);
        String normRef = QMSAgentService.normalizeCounterInput(turnRefText);
        String normNid = QMSAgentService.normalizeCounterInput(nationalIdText).replaceAll("[\\s-]+", "");
        boolean searchEnabled = !normSearch.isEmpty();

        boolean hasValidIdentity = matchedCachedTurn
                || (!normRef.isEmpty() && QMSAgentService.isValidIranianNationalId(normNid));

        boolean issueEnabled = hasValidIdentity;
        if (issueEnabled && !matchedCachedTurn && serviceSelectorVisible) {
            issueEnabled = selectedServiceId != null && !selectedServiceId.isBlank();
        }
        return new ButtonState(
                searchEnabled,
                hasValidIdentity,
                issueEnabled,
                hasValidIdentity,
                true
        );
    }

    private void setBusy(boolean busy) {
        this.busy = busy;
        refreshActionButtonsState();
    }

    private void setFeedback(String message, Color color) {
        feedbackLabel.setForeground(color);
        feedbackLabel.setText(message != null ? message : " ");
    }

    private record ServiceChoice(String id, String title) {
        @Override
        public String toString() {
            return title != null ? title : "";
        }
    }

    /**
     * Restricts input strictly to ASCII digits (normalizing Persian/Arabic numerals, max 10 digits).
     */
    private static final class NationalIdDigitsDocumentFilter extends DocumentFilter {
        @Override
        public void insertString(FilterBypass fb, int offset, String string, AttributeSet attr)
                throws BadLocationException {
            replace(fb, offset, 0, string, attr);
        }

        @Override
        public void replace(FilterBypass fb, int offset, int length, String text, AttributeSet attrs)
                throws BadLocationException {
            String sanitized = QMSAgentService.normalizeCounterInput(text).replaceAll("[^0-9]", "");
            String current = fb.getDocument().getText(0, fb.getDocument().getLength());
            String next = current.substring(0, offset) + sanitized + current.substring(offset + length);
            if (next.length() <= 10) {
                super.replace(fb, offset, length, sanitized, attrs);
            } else {
                int remaining = 10 - (current.length() - length);
                if (remaining > 0 && sanitized.length() > remaining) {
                    super.replace(fb, offset, length, sanitized.substring(0, remaining), attrs);
                }
            }
        }
    }
}
