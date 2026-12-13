// SPDX-License-Identifier: GPL-2.0-only
/*
 * PD2505: the existing cnss2 provider needs a consumer for vivo's wonder
 * driver. Platform matching by name was also used by AirDropVivoCN.
 * No Wi-Fi driver replacement, synthetic provider or vendor ops.
 */
#include <linux/module.h>
#include <linux/of.h>
#include <linux/platform_device.h>
#include <linux/of_platform.h>
#include <linux/slab.h>

#define LINK_NAME "wondertap-provider"
static struct platform_device *consumer;
static struct device_node *container;
static struct property *link_prop;

/* OF keeps removed properties on the deadprops list. Their name and value
 * must outlive the module even if device registration fails. */
struct iqoo_link {
	struct property prop;
	char name[sizeof(LINK_NAME)];
	__be32 handle;
};

static void iqoo_unlink(void)
{
	if (consumer)
		platform_device_unregister(consumer);
	if (link_prop)
		of_remove_property(container, link_prop);
	of_node_put(container);
}

static int __init iqoo_link_init(void)
{
	struct device_node *provider, *original;
	struct platform_device *pdev;
	struct iqoo_link *link;
	int ret = -ENODEV;

	original = of_find_compatible_node(NULL, NULL, "google,wonder-drv-v1");
	if (original) {
		of_node_put(original);
		return -EEXIST;
	}
	provider = of_find_node_by_path("/soc/qcom,cnss-vendor-wlan-wonder");
	if (!provider)
		return -ENODEV;
	if (!provider->phandle || !of_device_is_compatible(provider, "qcom,cnss-vendor-wlan-wonder"))
		goto out;
	pdev = of_find_device_by_node(provider);
	if (!pdev)
		goto out;
	if (!device_is_bound(&pdev->dev) || !platform_get_drvdata(pdev)) {
		pr_err("iqoo_wonder_link: provider is not ready\n");
		put_device(&pdev->dev);
		goto out;
	}
	put_device(&pdev->dev);

	/* This pinctrl group has no platform device. Leave all pins untouched. */
	container = of_find_node_by_path("/soc/pinctrl@f000000/cnss_pins");
	if (!container)
		goto out;
	ret = -EEXIST;
	pdev = of_find_device_by_node(container);
	if (pdev) {
		put_device(&pdev->dev);
		goto rollback;
	}
	if (of_find_property(container, "compatible", NULL) ||
	    of_find_property(container, LINK_NAME, NULL))
		goto rollback;
	ret = -ENOMEM;
	link = kzalloc(sizeof(*link), GFP_KERNEL);
	if (!link)
		goto rollback;
	memcpy(link->name, LINK_NAME, sizeof(LINK_NAME));
	link->handle = cpu_to_be32(provider->phandle);
	link->prop.name = link->name;
	link->prop.value = &link->handle;
	link->prop.length = sizeof(link->handle);
	ret = of_add_property(container, &link->prop);
	if (ret)
		goto rollback;
	link_prop = &link->prop;
	ret = -ENOMEM;
	pdev = platform_device_alloc("wonder", PLATFORM_DEVID_NONE);
	if (!pdev)
		goto rollback;
	pdev->dev.of_node = of_node_get(container);
	ret = platform_device_add(pdev);
	if (ret) {
		platform_device_put(pdev);
		goto rollback;
	}
	consumer = pdev;
	if (!device_is_bound(&pdev->dev)) {
		pr_err("iqoo_wonder_link: no consumer driver bound\n");
		ret = -ENODEV;
		goto rollback;
	}
	pr_info("iqoo_wonder_link: consumer bound to native provider\n");
	goto out;
rollback:
	iqoo_unlink();
out:
	of_node_put(provider);
	return ret;
}

module_init(iqoo_link_init);
module_exit(iqoo_unlink);
MODULE_DESCRIPTION("PD2505 native Wonder consumer link");
MODULE_LICENSE("GPL");
