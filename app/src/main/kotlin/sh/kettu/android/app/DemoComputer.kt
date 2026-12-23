package sh.kettu.android.app

import sh.kettu.android.ui.common.HostLinkVisual
import sh.kettu.kit.core.HostChannel
import sh.kettu.kit.remote.KnownHost

/** A made-up computer a Debug build can show, and the connection it is shown with. */
internal class DemoComputer(val known: KnownHost, val channel: HostChannel, val link: HostLinkVisual?)
