package com.zafta.client.agent;

import com.zafta.client.agent.system.RuntimeIntegrityGuard;
import com.zafta.client.agent.system.SingleInstanceLock;
import com.zafta.client.agent.ui.MainFrame;
import com.zafta.client.agent.ui.UIInitializer;
import com.zafta.client.agent.ui.dialogs.DialogUtils;

import javax.swing.*;

public class MyGuiApp {

    public static void main(String[] args) {
        RuntimeIntegrityGuard.enforceOnBootstrap();
        SingleInstanceLock.configureWritableLogPath();
        UIInitializer.init(UIInitializer.loadPersistedDarkMode());
        if (SingleInstanceLock.isAlreadyRunning()) {
            DialogUtils.error(null, "یک نسخه از برنامه از قبل در حال اجراست");
            System.exit(1);
        }

        SwingUtilities.invokeLater(() -> {
            MainFrame frame = new MainFrame();
            frame.hideFrame();
            //frame.showFrame();
        });
    }
}
