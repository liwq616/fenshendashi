package top.niunaijun.blackboxa.view.fake

import android.view.View
import android.view.ViewGroup
import cbfg.rvadapter.RVHolder
import cbfg.rvadapter.RVHolderFactory
import top.niunaijun.blackbox.fake.frameworks.BLocationManager
import top.niunaijun.blackboxa.R
import top.niunaijun.blackboxa.bean.FakeLocationBean
import top.niunaijun.blackboxa.databinding.ItemFakeBinding
import top.niunaijun.blackboxa.util.getString
import java.util.Locale

class FakeLocationAdapter : RVHolderFactory() {

    override fun createViewHolder(parent: ViewGroup?, viewType: Int, item: Any): RVHolder<out Any> {
        return FakeLocationVH(inflate(R.layout.item_fake, parent))
    }

    class FakeLocationVH(itemView: View) : RVHolder<FakeLocationBean>(itemView) {

        private val binding = ItemFakeBinding.bind(itemView)

        override fun setContent(item: FakeLocationBean, isSelected: Boolean, payload: Any?) {
            binding.icon.setImageDrawable(item.icon)
            binding.name.text = item.name
            val loc = item.fakeLocation
            when {
                loc == null || loc.isEmpty() || item.fakeLocationPattern == BLocationManager.CLOSE_MODE -> {
                    binding.fakeLocation.text = getString(R.string.real_location)
                    binding.cornerLabel.visibility = View.INVISIBLE
                }
                item.fakeLocationPattern == BLocationManager.GLOBAL_MODE -> {
                    binding.fakeLocation.text = String.format(
                        Locale.US,
                        "[全局] %.5f, %.5f",
                        loc.latitude,
                        loc.longitude
                    )
                    binding.cornerLabel.visibility = View.VISIBLE
                }
                else -> {
                    binding.fakeLocation.text = String.format(
                        Locale.US,
                        "[独立] %.5f, %.5f",
                        loc.latitude,
                        loc.longitude
                    )
                    binding.cornerLabel.visibility = View.VISIBLE
                }
            }
        }
    }
}
