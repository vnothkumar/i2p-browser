package org.i2pbrowser.app

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.DialogFragment
import org.i2pbrowser.app.databinding.DialogSettingsBinding

/**
 * Minimal local settings dialog for external I2P proxy configuration,
 * explicit loopback router-console toggle, and local-only .i2p autocomplete hosts.
 */
class SettingsDialogFragment : DialogFragment() {

    interface Listener {
        fun onSettingsUpdated(newSettings: ProxySettings)
        fun onLocalHostsUpdated()
    }

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val binding = DialogSettingsBinding.inflate(LayoutInflater.from(requireContext()))
        val store = BrowserSettings(requireContext())
        val current = store.getProxySettings()

        binding.proxyHostInput.setText(current.proxyHost)
        binding.proxyPortInput.setText(current.proxyPort.toString())
        binding.allowRouterConsoleSwitch.isChecked = current.allowRouterConsole
        binding.consoleHostInput.setText(current.routerConsoleHost)
        binding.consolePortInput.setText(current.routerConsolePort.toString())

        val updateConsoleFieldsEnabled = { enabled: Boolean ->
            binding.consoleHostInput.isEnabled = enabled
            binding.consolePortInput.isEnabled = enabled
        }
        updateConsoleFieldsEnabled(current.allowRouterConsole)
        binding.allowRouterConsoleSwitch.setOnCheckedChangeListener { _, isChecked ->
            updateConsoleFieldsEnabled(isChecked)
        }

        binding.addHostButton.setOnClickListener {
            val rawHost = binding.localHostInput.text?.toString().orEmpty()
            if (store.addLocalHost(rawHost)) {
                binding.localHostInput.setText("")
                (activity as? Listener)?.onLocalHostsUpdated()
                Toast.makeText(requireContext(), "Added local .i2p host", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(
                    requireContext(),
                    "Enter a valid .i2p hostname (e.g., example.i2p)",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        binding.resetHostsButton.setOnClickListener {
            store.clearLocalHostsToDefaults()
            (activity as? Listener)?.onLocalHostsUpdated()
            Toast.makeText(requireContext(), "Local .i2p host list reset", Toast.LENGTH_SHORT).show()
        }

        return AlertDialog.Builder(requireContext())
            .setTitle(R.string.settings_title)
            .setView(binding.root)
            .setPositiveButton(R.string.settings_save) { _, _ ->
                val proxyHost = binding.proxyHostInput.text?.toString()?.trim()
                    ?.ifEmpty { ProxySettings.DEFAULT_PROXY_HOST }
                    ?: ProxySettings.DEFAULT_PROXY_HOST
                val proxyPort = binding.proxyPortInput.text?.toString()?.toIntOrNull()
                    ?.takeIf { it in 1..65535 }
                    ?: ProxySettings.DEFAULT_PROXY_PORT

                val allowConsole = binding.allowRouterConsoleSwitch.isChecked
                val rawConsoleHost = binding.consoleHostInput.text?.toString()?.trim()
                    ?: ProxySettings.DEFAULT_ROUTER_CONSOLE_HOST
                val consoleHost = if (I2pPolicy.isLoopbackHost(rawConsoleHost)) {
                    rawConsoleHost
                } else {
                    Toast.makeText(
                        requireContext(),
                        "Router console host restricted to loopback (127.0.0.1)",
                        Toast.LENGTH_SHORT
                    ).show()
                    ProxySettings.DEFAULT_ROUTER_CONSOLE_HOST
                }
                val consolePort = binding.consolePortInput.text?.toString()?.toIntOrNull()
                    ?.takeIf { it in 1..65535 }
                    ?: ProxySettings.DEFAULT_ROUTER_CONSOLE_PORT

                val updated = ProxySettings(
                    proxyHost = proxyHost,
                    proxyPort = proxyPort,
                    allowRouterConsole = allowConsole,
                    routerConsoleHost = consoleHost,
                    routerConsolePort = consolePort
                )
                store.saveProxySettings(updated)
                (activity as? Listener)?.onSettingsUpdated(updated)
            }
            .setNegativeButton(R.string.settings_cancel, null)
            .create()
    }

    companion object {
        const val TAG = "SettingsDialogFragment"
    }
}
